// Account sync: one saved setup per Nuvio account (Live TV, app settings and Sift settings), the same
// service the Nuvio + IPTV apps talk to.
//
//   GET    /v1/setup           -> 200 { revision, tag, data } | 304 nothing new | 404 nothing saved
//   PUT    /v1/setup           <- { baseRevision, baseTag?, device, data }
//                              -> 200 { revision, tag } | 409 another device saved first | 413 | 429
//   GET    /v1/setup/previous  -> 200 { data, currentRevision } | 404
//   DELETE /v1/setup           -> 200
//
// A setup holds TV logins, so it is packed and encrypted before it is stored, under a name that
// can't be traced to the account. The server's key never leaves it; there is no way to list or
// open somebody else's setup through this service.
//
// Staying free: the apps ask often and save rarely. "Anything new?" is answered from the CDN's copy
// (free, at most a minute old) by comparing tags; only a real change costs a write.

const crypto = require('crypto');
const zlib = require('zlib');
const { readDoc, writeDoc, removeDoc, hasRedis, fail } = require('./store.js');

const MAX_DATA_BYTES = 3_000_000;      // what an app may send
const MAX_SEALED_BYTES = 700_000;      // what is stored, packed and encrypted
const MAX_KEYS = 5_000;
const MAX_SAVES_PER_DAY = 60;
const DAY_MS = 24 * 60 * 60_000;
const BURST_MS = 10 * 60_000;          // saves this close together count as one change for "previous"
const FORMAT = Buffer.from('SS1');

// ---------------------------------------------------------------- names and encryption

function derive(info, salt = 'nuvio-sift-setup') {
  const secret = process.env.SIFT_SETUP_KEY || process.env.BLOB_READ_WRITE_TOKEN;
  if (!secret || (!process.env.BLOB_READ_WRITE_TOKEN && !hasRedis())) throw fail('storage is not set up', 503);
  return Buffer.from(crypto.hkdfSync('sha256', secret, salt, info, 32));
}

const nameOf = (userId) => crypto.createHmac('sha256', derive('name')).update(userId).digest('hex').slice(0, 40);

function seal(name, record) {
  const packed = zlib.brotliCompressSync(Buffer.from(JSON.stringify(record), 'utf8'), {
    // A window this wide also finds the previous copy inside the record, so keeping it costs next to nothing.
    params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 5, [zlib.constants.BROTLI_PARAM_LGWIN]: 22 },
  });
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', derive('data', name), iv);
  cipher.setAAD(Buffer.from(name));
  return Buffer.concat([FORMAT, iv, cipher.update(packed), cipher.final(), cipher.getAuthTag()]);
}

/** The record, or null if the stored copy cannot be read. */
function open(name, sealed) {
  const start = FORMAT.length + 12;
  if (sealed.length < start + 16 || !sealed.subarray(0, FORMAT.length).equals(FORMAT)) return null;
  try {
    const decipher = crypto.createDecipheriv('aes-256-gcm', derive('data', name), sealed.subarray(FORMAT.length, start));
    decipher.setAAD(Buffer.from(name));
    decipher.setAuthTag(sealed.subarray(-16));
    const packed = Buffer.concat([decipher.update(sealed.subarray(start, -16)), decipher.final()]);
    return JSON.parse(zlib.brotliDecompressSync(packed, { maxOutputLength: 20_000_000 }).toString('utf8'));
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------- where it is kept

const docName = (name) => `setup/${name}.bin`;

/** An unreadable backup is a storage failure. Never let a device replace it as a first save. */
async function load(name, knownTag = null) {
  const doc = await readDoc(docName(name), { etag: knownTag });
  if (doc.status !== 'found') return doc;
  const record = open(name, doc.body);
  if (!record) throw fail('saved setup is unreadable', 502);
  return { status: 'found', etag: doc.etag, record };
}

/** Saves over the version with [expectedTag], or only when nothing is there (null). -> the new tag, or null on a conflict. */
async function store(name, expectedTag, record) {
  const sealed = seal(name, record);
  if (sealed.length > MAX_SEALED_BYTES) throw fail('this setup is too big to sync', 413);
  return writeDoc(docName(name), sealed, expectedTag, 'application/octet-stream');
}

// ---------------------------------------------------------------- the service

const number = (value) => (Number.isSafeInteger(Number(value)) && Number(value) > 0 ? Number(value) : 0);
/** A tag as an app sends it back. Whatever compresses an answer on its way marks the tag as weak (W/"…"); it is the same one. */
const cleanTag = (value) => /^(?:W\/)?("[\w-]{8,80}")$/.exec(typeof value === 'string' ? value.trim() : '')?.[1] || null;

function checkData(data) {
  if (!data || typeof data !== 'object' || Array.isArray(data)) throw fail('data is missing', 400);
  const entries = Object.entries(data);
  if (entries.length > MAX_KEYS) throw fail('this setup is too big to sync', 413);
  for (const [key, value] of entries) {
    if (key.length > 300 || !value || typeof value !== 'object' || typeof value.t !== 'string' || !('v' in value)) {
      throw fail('data is not a setup', 400);
    }
  }
  return data;
}

/** The same settings, whatever order they were written in. */
function sameData(a, b) {
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length &&
    keys.every((key) => key in b && a[key].t === b[key].t && JSON.stringify(a[key].v) === JSON.stringify(b[key].v));
}

/** [knownTag] and [knownRevision] are what this device got last time; then the answer may be "nothing new". */
async function getSetup(userId, { knownTag = null, knownRevision = 0 } = {}) {
  const found = await load(nameOf(userId), cleanTag(knownTag));
  if (found.status === 'none') return { status: 404, body: { error: 'nothing saved' } };
  if (found.status === 'same') return { status: 304, tag: found.etag };
  const { revision, data, device, savedAt } = found.record;
  // The CDN still has the copy from before this device's own save: that is no news.
  if (cleanTag(knownTag) && number(knownRevision) > revision) return { status: 304, tag: cleanTag(knownTag) };
  // The tag is part of the answer itself: not every app gets to see the headers.
  return { status: 200, tag: found.etag, body: { revision, tag: found.etag, data, device, savedAt } };
}

async function putSetup(userId, body) {
  const data = checkData(body?.data);
  const base = number(body.baseRevision);
  if (base >= 2 ** 31 - 1) throw fail('invalid revision', 400);
  const name = nameOf(userId);
  const found = await load(name);
  const current = found.record || null;
  const now = Date.now();

  let expectedTag = null; // nothing saved yet: create it, never overwrite
  if (current) {
    if (current.revision === base && body.baseTag && cleanTag(body.baseTag) !== found.etag) {
      return { status: 409, body: { error: 'saved copy changed', revision: current.revision } };
    }
    if (current.revision > base) return { status: 409, body: { error: 'another device saved first', revision: current.revision } };
    // An older copy than the one this device built on: the CDN is behind, so the store decides by tag.
    expectedTag = current.revision === base ? found.etag : cleanTag(body.baseTag);
    if (!expectedTag) return { status: 409, body: { error: 'another device saved first', revision: current.revision } };
    if (current.revision === base && sameData(current.data, data)) return { status: 200, tag: found.etag, body: { revision: base, tag: found.etag } };
  }

  const saves = (current?.saves || []).filter((at) => at > now - DAY_MS && at <= now);
  if (saves.length >= MAX_SAVES_PER_DAY) return { status: 429, body: { error: 'too many saves today' } };

  // "Previous" is the setup from before the latest round of changes, not from a few clicks ago.
  const keepOlder = current?.previous && now - current.savedAt < BURST_MS;
  const previous = !current ? null : keepOlder ? current.previous : { savedAt: current.savedAt, data: current.data };
  const record = {
    // Seconds since 1970, so numbers keep rising even after a saved copy was deleted.
    revision: Math.max(base + 1, (current?.revision || 0) + 1, Math.floor(now / 1000)),
    savedAt: now,
    device: String(body.device || '').slice(0, 80),
    data,
    previous,
    saves: [...saves, now],
  };
  const tag = await store(name, expectedTag, record);
  if (!tag) return { status: 409, body: { error: 'another device saved first' } };
  return { status: 200, tag, body: { revision: record.revision, tag } };
}

async function getPreviousSetup(userId) {
  const { record } = await load(nameOf(userId));
  if (!record?.previous) return { status: 404, body: { error: 'no earlier copy' } };
  return { status: 200, body: { data: record.previous.data, savedAt: record.previous.savedAt, currentRevision: record.revision } };
}

async function deleteSetup(userId) {
  await removeDoc(docName(nameOf(userId)));
  return { status: 200, body: { deleted: true } };
}

module.exports = { load, store, nameOf, cleanTag, getSetup, putSetup, getPreviousSetup, deleteSetup, MAX_DATA_BYTES, _nameOf: nameOf, _open: open, _docName: docName };
