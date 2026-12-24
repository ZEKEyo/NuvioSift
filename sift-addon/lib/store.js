// Where the website keeps its data. Two free stores, both over plain HTTPS (no packages needed):
//
//  - Vercel Blob (always connected): files. The free plan allows 2,000 writes *and lists* a month
//    for everybody together, and locks the store for 30 days when that is used up. Reading a file
//    the CDN already holds costs nothing, so reads go to the file's own link and never list.
//    The CDN can be up to a minute behind a write; writes are checked by the store itself (ETag).
//  - Upstash Redis (only when the project is connected to it): 500,000 free commands a month.
//    Account sync and the scene hub use it when it is there.
//
// Without a token (local tests) files stay in memory.

const crypto = require('crypto');

const BLOB_API = 'https://vercel.com/api/blob';
const BLOB_API_VERSION = '13';
const TIMEOUT_MS = 12_000;

const memFiles = new Map(); // pathname -> { etag, body }

const fail = (message, status = 502) => Object.assign(new Error(message), { status });
const md5Tag = (body) => `"${crypto.createHash('md5').update(body).digest('hex')}"`;
/** The CDN marks the tag of a text file it sent compressed as weak (W/"…"). Writes are checked with the plain tag. */
const plainTag = (value) => (value || '').replace(/^W\//, '');

function blobStore() {
  const token = process.env.BLOB_READ_WRITE_TOKEN;
  if (!token) return null;
  const storeId = token.split('_')[3] || '';
  if (!storeId) throw fail('storage is not set up', 503);
  return { token, storeId };
}

const fileLink = (store, pathname) =>
  `https://${store.storeId.toLowerCase()}.public.blob.vercel-storage.com/${pathname.split('/').map(encodeURIComponent).join('/')}`;

/**
 * Reads a file. With `etag`, a file that is still the same comes back as `same`, without its content.
 * -> { status: 'found', etag, body } | { status: 'same', etag } | { status: 'none' }
 * Throws when the store can't be reached, so a failure is never mistaken for "nothing there".
 */
async function readFile(pathname, { etag = null } = {}) {
  const store = blobStore();
  if (!store) {
    const file = memFiles.get(pathname);
    if (!file) return { status: 'none' };
    return etag && file.etag === etag ? { status: 'same', etag } : { status: 'found', ...file };
  }
  const res = await fetch(fileLink(store, pathname), {
    headers: etag ? { 'if-none-match': etag } : {},
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  if (res.status === 304) return { status: 'same', etag };
  if (res.status === 404) return { status: 'none' };
  if (!res.ok) throw fail(`storage read failed (${res.status})`);
  const body = Buffer.from(await res.arrayBuffer());
  return { status: 'found', etag: plainTag(res.headers.get('etag')) || md5Tag(body), body };
}

/**
 * Writes a file: over the version with the ETag `ifMatch`, only if it doesn't exist yet (`onlyNew`),
 * or over whatever is there (neither). -> { status: 'saved', etag } | { status: 'conflict' }
 */
async function writeFile(pathname, body, { contentType = 'application/json', ifMatch = null, onlyNew = false } = {}) {
  const bytes = Buffer.isBuffer(body) ? body : Buffer.from(body, 'utf8');
  const store = blobStore();
  if (!store) {
    const old = memFiles.get(pathname);
    if ((onlyNew && old) || (ifMatch && (!old || old.etag !== ifMatch))) return { status: 'conflict' };
    const etag = md5Tag(bytes);
    memFiles.set(pathname, { etag, body: bytes });
    return { status: 'saved', etag };
  }
  const res = await fetch(`${BLOB_API}/?${new URLSearchParams({ pathname })}`, {
    method: 'PUT',
    headers: {
      authorization: `Bearer ${store.token}`,
      'x-api-version': BLOB_API_VERSION,
      'x-vercel-blob-store-id': store.storeId,
      'x-vercel-blob-access': 'public',
      'x-content-type': contentType,
      'x-add-random-suffix': '0',
      'x-allow-overwrite': onlyNew ? '0' : '1',
      ...(ifMatch ? { 'x-if-match': ifMatch } : {}),
    },
    body: bytes,
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  if (res.ok) {
    const saved = await res.json().catch(() => ({}));
    return { status: 'saved', etag: plainTag(saved.etag) || md5Tag(bytes) };
  }
  const { code = '', message = '' } = (await res.json().catch(() => ({})))?.error || {};
  if (res.status === 412 || code === 'precondition_failed' || (onlyNew && /already exists/i.test(message)) || (ifMatch && code === 'not_found')) {
    return { status: 'conflict' };
  }
  throw fail(`storage write failed (${res.status}${code ? ` ${code}` : ''})`);
}

async function removeFile(pathname) {
  const store = blobStore();
  if (!store) {
    memFiles.delete(pathname);
    return;
  }
  const res = await fetch(`${BLOB_API}/delete`, {
    method: 'POST',
    headers: {
      authorization: `Bearer ${store.token}`,
      'x-api-version': BLOB_API_VERSION,
      'x-vercel-blob-store-id': store.storeId,
      'content-type': 'application/json',
    },
    body: JSON.stringify({ urls: [fileLink(store, pathname)] }),
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  if (!res.ok && res.status !== 404) throw fail(`storage delete failed (${res.status})`);
}

// ---------------------------------------------------------------- Redis (optional)

function redisStore() {
  const url = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL;
  const token = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN;
  return url && token ? { url, token } : null;
}

const hasRedis = () => redisStore() !== null;

/** Runs one command, e.g. redis('GET', 'key'). */
async function redis(...command) {
  const store = redisStore();
  if (!store) throw fail('storage is not set up', 503);
  const res = await fetch(store.url, {
    method: 'POST',
    headers: { authorization: `Bearer ${store.token}`, 'content-type': 'application/json' },
    body: JSON.stringify(command),
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  const reply = await res.json().catch(() => ({}));
  if (!res.ok || reply.error) throw fail(`storage command ${command[0]} failed (${res.status})`);
  return reply.result;
}

// ---------------------------------------------------------------- small documents that change

const KEEP_SECONDS = 400 * 24 * 60 * 60; // a document nobody touched for over a year goes away
const KEEP_NOTHING_SECONDS = 24 * 60 * 60;

// Saves only while the stored tag is the expected one ('' = nothing stored).
const REPLACE_IF_SAME = `
local now = redis.call('HGET', KEYS[1], 'tag') or ''
if now ~= ARGV[1] then return 'conflict' end
redis.call('HSET', KEYS[1], 'tag', ARGV[2], 'body', ARGV[3])
redis.call('EXPIRE', KEYS[1], ARGV[4])
return 'saved'`;

/**
 * Reads a document, from Redis when it is connected, else from its file. Same answers as [readFile].
 * With `orFile`, a document Redis doesn't know yet is taken over from the file it was kept in before.
 */
async function readDoc(name, { etag = null, orFile = false } = {}) {
  if (!hasRedis()) return readFile(name, { etag });
  if (etag && (await redis('HGET', name, 'tag')) === etag) return { status: 'same', etag };
  const [tag, body] = await redis('HMGET', name, 'tag', 'body');
  if (tag) return { status: 'found', etag: tag, body: Buffer.from(body || '', 'base64') };
  if (tag === '' || !orFile) return { status: 'none' };
  const file = await readFile(name);
  if (file.status === 'found') {
    await redis('EVAL', REPLACE_IF_SAME, 1, name, '', file.etag, file.body.toString('base64'), KEEP_SECONDS);
  } else {
    await redis('EVAL', REPLACE_IF_SAME, 1, name, '', '', '', KEEP_NOTHING_SECONDS);
  }
  return file;
}

/** Saves over the version with `expectedEtag`, or only when nothing is there (null). -> the new tag, or null on a conflict. */
async function writeDoc(name, body, expectedEtag, contentType = 'application/json') {
  const bytes = Buffer.isBuffer(body) ? body : Buffer.from(body, 'utf8');
  if (hasRedis()) {
    const etag = md5Tag(bytes);
    const result = await redis('EVAL', REPLACE_IF_SAME, 1, name, expectedEtag || '', etag, bytes.toString('base64'), KEEP_SECONDS);
    return result === 'saved' ? etag : null;
  }
  const saved = await writeFile(name, bytes, { contentType, ifMatch: expectedEtag, onlyNew: !expectedEtag });
  return saved.status === 'saved' ? saved.etag : null;
}

async function removeDoc(name) {
  if (hasRedis()) await redis('DEL', name);
  else await removeFile(name);
}

module.exports = { readFile, writeFile, readDoc, writeDoc, removeDoc, hasRedis, fail, _memFiles: memFiles };
