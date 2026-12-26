// Offline test of account sync (/v1/setup) and of how the free stores are used: a pretend Nuvio
// sign-in, a pretend Vercel Blob (with a CDN that can lag behind) and a pretend Redis.
//
// `node test-sync.js --serve` keeps that service running instead, for the apps' own sync test
// (AccountSyncTest in NuvioApp): start the test with SIFT_SYNC_TEST_URL set to the address it prints.
const assert = require('assert');
const crypto = require('crypto');
const http = require('http');

const STORE_HOST = 'https://teststore1.public.blob.vercel-storage.com/';
const files = new Map();       // what the store really holds: pathname -> { etag, body }
const cdn = new Map();         // what the CDN serves
const redisDb = new Map();
let cdnLag = false;
let storeDown = false;
let counts;
const resetCounts = () => { counts = { put: 0, del: 0, list: 0, cdnMiss: 0, redis: 0, nuvio: 0 }; };
resetCounts();

const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' });
const strangerKey = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' }).privateKey;
const KEY_ID = 'test-key';

const reply = (status, body, headers = {}) => new Response(body === undefined ? null : body, { status, headers });
const json = (status, value) => reply(status, JSON.stringify(value), { 'content-type': 'application/json' });

globalThis.fetch = async (url, init = {}) => {
  url = String(url);
  const headers = new Headers(init.headers);
  if (url.endsWith('/auth/v1/.well-known/jwks.json')) {
    return json(200, { keys: [{ ...publicKey.export({ format: 'jwk' }), kid: KEY_ID, alg: 'ES256', use: 'sig' }] });
  }
  if (url === 'https://api.nuvio.tv/auth/v1/user') {
    counts.nuvio++;
    const claims = JSON.parse(Buffer.from(headers.get('authorization').split('.')[1], 'base64url').toString());
    return headers.get('apikey') === 'public-key' && claims.good ? json(200, { id: claims.sub }) : json(401, { message: 'no' });
  }
  if (url.startsWith(STORE_HOST)) {
    if (storeDown) return reply(500, 'down');
    const name = decodeURIComponent(new URL(url).pathname.slice(1));
    if (!cdn.has(name)) {
      counts.cdnMiss++;
      if (files.has(name)) cdn.set(name, files.get(name));
    }
    const file = cdn.get(name);
    if (!file) return reply(404, 'Blob not found');
    const etag = name.endsWith('.json') ? `W/${file.etag}` : file.etag; // text is sent compressed
    if ((headers.get('if-none-match') || '').replace('W/', '') === file.etag) return reply(304, undefined, { etag });
    return reply(200, file.body, { etag });
  }
  if (url.startsWith('https://vercel.com/api/blob')) {
    assert.strictEqual(headers.get('authorization'), 'Bearer vercel_blob_rw_TestStore1_secret');
    if (storeDown) return reply(500, '{}');
    if (init.method === 'PUT') {
      counts.put++;
      const name = new URL(url).searchParams.get('pathname');
      const old = files.get(name);
      const ifMatch = headers.get('x-if-match');
      if (ifMatch && old?.etag !== ifMatch) return json(412, { error: { code: 'precondition_failed', message: 'Precondition failed' } });
      if (headers.get('x-allow-overwrite') === '0' && old) return json(400, { error: { code: 'bad_request', message: 'This blob already exists, use `allowOverwrite: true`' } });
      const body = Buffer.from(init.body);
      const file = { etag: `"${crypto.createHash('md5').update(body).digest('hex')}"`, body };
      files.set(name, file);
      if (!cdnLag) cdn.delete(name);
      return json(200, { url: STORE_HOST + name, pathname: name, etag: file.etag });
    }
    if (init.method === 'POST' && url.endsWith('/delete')) {
      counts.del++;
      for (const link of JSON.parse(init.body).urls) {
        const name = decodeURIComponent(new URL(link).pathname.slice(1));
        files.delete(name);
        if (!cdnLag) cdn.delete(name);
      }
      return json(200, null);
    }
    counts.list++;
  }
  if (url === 'https://redis.test') {
    counts.redis++;
    const [command, ...args] = JSON.parse(init.body);
    if (command === 'HGET') return json(200, { result: redisDb.get(args[0])?.[args[1]] ?? null });
    if (command === 'HMGET') return json(200, { result: args.slice(1).map((field) => redisDb.get(args[0])?.[field] ?? null) });
    if (command === 'DEL') return json(200, { result: redisDb.delete(args[0]) ? 1 : 0 });
    if (command === 'EVAL') {
      const [, , key, expected, tag, body] = args;
      if ((redisDb.get(key)?.tag || '') !== expected) return json(200, { result: 'conflict' });
      redisDb.set(key, { tag, body });
      return json(200, { result: 'saved' });
    }
  }
  throw new Error(`unexpected ${init.method || 'GET'} ${url}`);
};

const ANNA = '11111111-1111-4111-8111-111111111111';
const BEN = '22222222-2222-4222-8222-222222222222';
const part = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
function token(sub, { key = privateKey, alg = 'ES256', minutes = 60, ...claims } = {}) {
  const text = `${part({ alg, kid: KEY_ID, typ: 'JWT' })}.${part({ sub, role: 'authenticated', exp: Math.floor(Date.now() / 1000) + minutes * 60, ...claims })}`;
  const signature = alg === 'ES256' ? crypto.sign('sha256', Buffer.from(text), { key, dsaEncoding: 'ieee-p1363' }) : crypto.randomBytes(32);
  return `${text}.${signature.toString('base64url')}`;
}
const text = (v) => ({ t: 'str', v });

// Keep the offline fixture independent of any credentials configured on a developer's machine.
for (const key of ['SIFT_SETUP_KEY', 'KV_REST_API_URL', 'KV_REST_API_TOKEN', 'UPSTASH_REDIS_REST_URL', 'UPSTASH_REDIS_REST_TOKEN']) delete process.env[key];
process.env.BLOB_READ_WRITE_TOKEN = 'vercel_blob_rw_TestStore1_secret';
const { handler } = require('./lib/addon.js');
const { _nameOf, _open, _docName } = require('./lib/setup.js');

const serve = process.argv.includes('--serve');
function forTheAppsTest(req, res) {
  const { pathname, searchParams } = new URL(req.url, 'http://localhost');
  if (pathname === '/test/lag') {
    cdnLag = searchParams.get('on') === 'true';
    if (!cdnLag) cdn.clear();
    return res.end('ok');
  }
  if (pathname !== '/test/token') return handler(req, res);
  const id = crypto.createHash('md5').update(searchParams.get('user')).digest('hex');
  res.end(token(`${id.slice(0, 8)}-${id.slice(8, 12)}-4${id.slice(13, 16)}-8${id.slice(17, 20)}-${id.slice(20)}`));
}

const server = http.createServer(serve ? forTheAppsTest : handler).listen(0, '127.0.0.1', async () => {
  if (serve) return console.log(`SIFT_SYNC_TEST_URL=http://127.0.0.1:${server.address().port}`);
  const call = (method, path, { as, body, headers = {} } = {}) => new Promise((resolve, reject) => {
    const request = http.request({ host: '127.0.0.1', port: server.address().port, path, method, headers: { ...(as ? { authorization: `Bearer ${as}` } : {}), ...headers } }, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const raw = Buffer.concat(chunks).toString();
        let parsed = null;
        try { parsed = JSON.parse(raw); } catch {}
        resolve({ status: res.statusCode, headers: res.headers, raw, body: parsed });
      });
    });
    request.on('error', reject);
    request.end(body ? JSON.stringify(body) : undefined);
  });
  const realNow = Date.now;
  const quiet = console.error;
  console.error = () => {};

  async function wholeRound(storeName) {
    const anna = token(ANNA), ben = token(BEN);
    const first = { playlists: text('[{"url":"http://tv.example/get.php?username=anna&password=hunter2"}]'), favorites: text('["one"]') };

    // Nothing saved yet, then the first save. A second device that also thinks it's first is refused.
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna })).status, 404);
    const saved = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, device: 'TV', deviceId: 'x', data: first } });
    assert.strictEqual(saved.status, 200, saved.raw);
    assert(saved.body.revision > 1_700_000_000 && saved.body.revision < 2 ** 31, 'revisions fit the apps\' number type');
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { favorites: text('[]') } } })).status, 409);

    // Another device gets it; asking again with what it has is answered with "nothing new".
    const got = await call('GET', '/v1/setup', { as: anna });
    assert.deepStrictEqual([got.status, got.body.revision, got.body.data], [200, saved.body.revision, first]);
    assert.strictEqual(got.headers['cache-control'], 'private, no-store');
    assert.strictEqual(got.headers.etag, saved.headers.etag);
    assert(got.body.tag, 'the apps read the tag from the answer');
    assert.deepStrictEqual([got.body.tag, saved.body.tag], [got.headers.etag, got.headers.etag]);
    const known = { 'if-none-match': got.body.tag, 'x-setup-revision': String(got.body.revision) };
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna, headers: known })).status, 304);
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna, headers: { 'if-none-match': `W/${got.body.tag}` } })).status, 304, 'weak tag');
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna, headers: { 'if-none-match': '"something-else"', 'x-setup-revision': '1' } })).status, 200);

    // Saving the same again writes nothing.
    resetCounts();
    const same = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: got.body.revision, data: { favorites: first.favorites, playlists: first.playlists } } });
    assert.deepStrictEqual([same.status, same.body.revision, same.body.tag, counts.put], [200, got.body.revision, got.body.tag, 0]);

    // A change, an outdated device, and the copy from before the change.
    const second = { ...first, favorites: text('["one","two"]') };
    const later = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: got.body.revision, baseTag: got.headers.etag, data: second } });
    assert.strictEqual(later.status, 200, later.raw);
    assert(later.body.revision > got.body.revision);
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: got.body.revision, data: first } })).status, 409);
    assert.deepStrictEqual((await call('GET', '/v1/setup', { as: anna, headers: known })).body.data, second);
    const before = await call('GET', '/v1/setup/previous', { as: anna });
    assert.deepStrictEqual([before.status, before.body.data, before.body.currentRevision], [200, first, later.body.revision]);

    // More changes right after still lead back to the setup from before them; a day later it moves on.
    const third = { ...first, favorites: text('["one","two","three"]') };
    const third1 = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: later.body.revision, data: third } });
    assert.deepStrictEqual((await call('GET', '/v1/setup/previous', { as: anna })).body.data, first);
    Date.now = () => realNow() + 30 * 60_000;
    const fourth = await call('PUT', '/v1/setup', { as: token(ANNA), body: { baseRevision: third1.body.revision, data: second } });
    assert.deepStrictEqual((await call('GET', '/v1/setup/previous', { as: token(ANNA) })).body.data, third);
    Date.now = realNow;

    // Ben sees nothing of it, and nothing readable is stored.
    assert.strictEqual((await call('GET', '/v1/setup', { as: ben })).status, 404);
    const stored = storeName === 'redis'
      ? Buffer.concat([...redisDb.values()].map((d) => Buffer.from(d.body, 'base64')))
      : Buffer.concat([...files.values()].map((f) => f.body));
    for (const secret of ['hunter2', 'anna', 'favorites', ANNA]) assert(!stored.includes(secret), `"${secret}" is stored in the clear`);
    for (const name of [...files.keys(), ...redisDb.keys()]) assert(!name.includes(ANNA) && !name.includes(ANNA.slice(0, 8)), 'file names don\'t show the account');
    assert.strictEqual(_open(_nameOf(BEN), stored), null, 'another account\'s key does not open it');

    // Deleted means gone; the next save starts over with a higher number.
    assert.strictEqual((await call('DELETE', '/v1/setup', { as: anna })).status, 200);
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna })).status, 404);
    assert.strictEqual((await call('GET', '/v1/setup/previous', { as: anna })).status, 404);
    const again = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: fourth.body.revision, data: first } });
    assert(again.status === 200 && again.body.revision > fourth.body.revision, again.raw);

    // At most so many saves a day.
    let revision = again.body.revision, status = 200;
    for (let i = 0; i < 70 && status === 200; i++) {
      const r = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: revision, data: { favorites: text(String(i)) } } });
      status = r.status;
      revision = r.body.revision || revision;
    }
    assert.strictEqual(status, 429);
    await call('DELETE', '/v1/setup', { as: anna });
  }

  try {
    // ---- who may use it
    for (const [what, as] of Object.entries({
      'no sign-in': undefined,
      'nonsense': 'abc.def.ghi',
      'signed by somebody else': token(ANNA, { key: strangerKey }),
      'expired': token(ANNA, { minutes: -5 }),
      'guest account': token(ANNA, { is_anonymous: true }),
      'only the public key': token(undefined, { role: 'anon' }),
      'changed text': token(ANNA).replace(/\.[^.]+\./, `.${part({ sub: BEN, role: 'authenticated', exp: 9e9 })}.`),
      'no signature': `${part({ alg: 'none' })}.${part({ sub: ANNA, role: 'authenticated', exp: 9e9 })}.x`,
    })) {
      assert.strictEqual((await call('GET', '/v1/setup', { as })).status, 401, what);
    }
    // Tokens of the older kind are checked by Nuvio, once.
    const older = token(ANNA, { alg: 'HS256', good: true });
    resetCounts();
    for (let i = 0; i < 3; i++) assert.strictEqual((await call('GET', '/v1/setup', { as: older, headers: { apikey: 'public-key' } })).status, 404);
    assert.strictEqual(counts.nuvio, 1);
    assert.strictEqual((await call('GET', '/v1/setup', { as: token(ANNA, { alg: 'HS256' }), headers: { apikey: 'public-key' } })).status, 401);

    // ---- Vercel Blob
    await wholeRound('blob');

    // Asking costs nothing while nothing changes, and no answer needs a "list".
    const anna = token(ANNA);
    const one = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { favorites: text('1') } } });
    await call('GET', '/v1/setup', { as: anna });
    resetCounts();
    const headers = { 'if-none-match': one.headers.etag, 'x-setup-revision': String(one.body.revision) };
    for (let i = 0; i < 5; i++) assert.strictEqual((await call('GET', '/v1/setup', { as: anna, headers })).status, 304);
    assert.deepStrictEqual(counts, { put: 0, del: 0, list: 0, cdnMiss: 0, redis: 0, nuvio: 0 });

    // The CDN lags behind: the device that just saved is not handed its own older setup back,
    // can save again, and a device that built on the older copy can't overwrite the new one.
    cdnLag = true;
    const two = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: one.body.revision, baseTag: one.headers.etag, data: { favorites: text('2') } } });
    assert.strictEqual(two.status, 200);
    const afterSave = await call('GET', '/v1/setup', { as: anna, headers: { 'if-none-match': two.headers.etag, 'x-setup-revision': String(two.body.revision) } });
    assert.strictEqual(afterSave.status, 304, 'an older copy is no news');
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: one.body.revision, baseTag: one.headers.etag, data: { favorites: text('lost') } } })).status, 409);
    const three = await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: two.body.revision, baseTag: `W/${two.body.tag}`, data: { favorites: text('3') } } });
    assert.strictEqual(three.status, 200, three.raw);
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: three.body.revision, data: { favorites: text('4') } } })).status, 409, 'without its tag it has to wait');
    cdnLag = false;
    cdn.clear();
    assert.deepStrictEqual((await call('GET', '/v1/setup', { as: anna })).body.data, { favorites: text('3') });

    // A store that is down is an error, never "nothing saved" (that would make apps start over).
    storeDown = true;
    cdn.clear();
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna })).status, 502);
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { favorites: text('x') } } })).status, 502);
    assert.strictEqual((await call('GET', '/scenes?id=tt1')).status, 502);
    storeDown = false;

    // Only configured, persistent storage may accept account data.
    const originalToken = process.env.BLOB_READ_WRITE_TOKEN;
    delete process.env.BLOB_READ_WRITE_TOKEN;
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { favorites: text('local') } } })).status, 503);
    process.env.BLOB_READ_WRITE_TOKEN = originalToken;

    // Changing the secret selects a different storage name.
    process.env.SIFT_SETUP_KEY = 'a new key';
    assert.strictEqual((await call('GET', '/v1/setup', { as: anna })).status, 404);
    delete process.env.SIFT_SETUP_KEY;
    const damaged = _docName(_nameOf(ANNA));
    const goodCopy = files.get(damaged);
    files.set(damaged, { etag: '"damaged-file"', body: Buffer.from('SS1 this is not a setup, just some longer text') });
    cdn.clear();
    for (const path of ['/v1/setup', '/v1/setup/previous']) {
      assert.strictEqual((await call('GET', path, { as: anna })).status, 502);
    }
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { favorites: text('5') } } })).status, 502);
    assert.strictEqual(files.get(damaged).etag, '"damaged-file"');
    files.set(damaged, goodCopy);
    cdn.clear();
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: three.body.revision, baseTag: one.body.tag, data: {} } })).status, 409);
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 2 ** 31, data: {} } })).status, 400);

    // Things that are not a setup, or too big.
    for (const data of [undefined, null, [], 'x', { a: 1 }, { a: { v: 1 } }, { a: { t: 'str' } }]) {
      assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data } })).status, 400, JSON.stringify(data));
    }
    assert.strictEqual((await call('PUT', '/v1/setup', { as: anna, body: { baseRevision: 0, data: { a: text('x'.repeat(3_100_000)) } } })).status, 413);
    assert.strictEqual((await call('PUT', '/v1/setup', { as: token(BEN), body: { baseRevision: 0, data: { a: text(crypto.randomBytes(1_000_000).toString('base64')) } } })).status, 413);
    assert.strictEqual((await call('POST', '/v1/setup', { as: anna, body: {} })).status, 405);
    assert.strictEqual((await call('GET', '/v1/other', { as: anna })).status, 404);

    // ---- recent activity: the newest item wins, whichever device saved last
    async function recentRound() {
      const anna = token(ANNA), ben = token(BEN);
      const put = (items, baseTag, as = anna) => call('PUT', '/v1/setup/recent', { as, body: { items, baseTag } });
      const get = (tag, as = anna) => call('GET', '/v1/setup/recent', { as, headers: tag ? { 'if-none-match': tag } : {} });
      const now = realNow();
      assert.strictEqual((await call('GET', '/v1/setup/recent')).status, 401);
      assert.strictEqual((await get()).status, 404);

      const phone = await put({ 'search:1:dune': { at: now - 5000, v: 'Dune' }, 'source:1:tt1': { at: now - 5000, v: 'old' }, 'nonsense': { at: 1, v: 'x' } });
      assert.strictEqual(phone.status, 200, phone.raw);
      assert.deepStrictEqual(Object.keys(phone.body.items).sort(), ['search:1:dune', 'source:1:tt1']);
      assert.strictEqual((await get(phone.body.tag)).status, 304);

      // A PC that never saw the phone's list adds to it; an older item doesn't undo a newer one.
      const pc = await put({ 'search:1:alien': { at: now - 1000, v: 'Alien' }, 'source:1:tt1': { at: now - 9000, v: 'older' } });
      assert.deepStrictEqual([pc.body.items['source:1:tt1'].v, Object.keys(pc.body.items).length], ['old', 3]);
      resetCounts();
      assert.strictEqual((await put(pc.body.items, pc.body.tag)).body.tag, pc.body.tag);
      assert.strictEqual(counts.put, 0, 'saving the same again writes nothing');

      // Removed on one device: another one that still has it doesn't bring it back.
      await put({ 'search:1:dune': { at: now, v: null } });
      assert.strictEqual((await put(phone.body.items)).body.items['search:1:dune'].v, null);

      // A clock that is a day ahead, the limits, and other accounts.
      const ahead = await put({ 'source:1:tt2': { at: now + 86_400_000, v: 'x' } });
      assert(ahead.body.items['source:1:tt2'].at <= realNow());
      const many = await put(Object.fromEntries(Array.from({ length: 40 }, (_, i) => [`search:2:q${i}`, { at: now - i, v: `q${i}` }])), undefined, ben);
      assert.deepStrictEqual(Object.keys(many.body.items).length, 12);
      assert(many.body.items['search:2:q0'] && !many.body.items['search:2:q12'] && !many.body.items['search:1:alien']);

      assert.strictEqual((await put('nope')).status, 400);
      let last;
      for (let i = 0; i < 20; i++) last = await put({ [`source:1:show${i}`]: { at: now + i, v: 'x' } });
      assert.strictEqual(last.status, 429);
      assert.strictEqual((await call('DELETE', '/v1/setup', { as: anna })).status, 200);
      assert.strictEqual((await get()).status, 404, 'deleting the setup deletes this too');
    }
    await recentRound();
    {
      // The CDN is behind: a device that saw the newest copy can still save, one that didn't has to wait.
      const as = token('33333333-3333-4333-8333-333333333333');
      const put = (items, baseTag) => call('PUT', '/v1/setup/recent', { as, body: { items, baseTag } });
      const one = await put({ 'search:1:a': { at: 1, v: 'a' } });
      await call('GET', '/v1/setup/recent', { as });
      cdnLag = true;
      const two = await put({ ...one.body.items, 'search:1:b': { at: 2, v: 'b' } }, one.body.tag);
      const three = await put({ ...two.body.items, 'search:1:c': { at: 3, v: 'c' } }, two.body.tag);
      assert.deepStrictEqual([three.status, Object.keys(three.body.items).length], [200, 3]);
      assert.strictEqual((await put({ 'search:1:d': { at: 4, v: 'd' } }, one.body.tag)).status, 409);
      cdnLag = false;
      cdn.clear();
      assert.strictEqual(Object.keys((await put({ 'search:1:d': { at: 4, v: 'd' } })).body.items).length, 4);
    }

    // ---- the shared captions and scenes use few writes
    const srt = (lines) => Array.from({ length: lines }, (_, i) => {
      const at = (s) => new Date(s * 1000).toISOString().slice(11, 19);
      return `${i + 1}\n${at(i * 4)},000 --> ${at(i * 4 + 3)},000\nLine ${i + 1}\n`;
    }).join('\n');
    const captions = (lines, extra) => call('POST', '/dubtitle', { body: { contentKey: 'tt7:1:1', altKeys: ['kitsu:7:1', 'tmdb:7:1:1'], srt: srt(lines), ...extra } });
    resetCounts();
    let minutes = 0;
    Date.now = () => realNow() + minutes * 60_000;
    for (let lines = 35; lines <= 700; lines += 35) { // an app that sends them every 35 lines, about every 3 minutes
      assert.strictEqual((await captions(lines)).status, 200);
      minutes += 3;
    }
    assert(counts.put <= 10, `a whole episode took ${counts.put} writes`);
    resetCounts();
    assert.strictEqual((await captions(720, { final: true })).body.saved, true, 'the finished captions are always kept');
    assert.strictEqual((await captions(400, { final: true })).body.keptExisting, true);
    assert.deepStrictEqual([counts.put, counts.list], [1, 0]);
    Date.now = realNow;
    for (const key of ['tt7:1:1', 'kitsu:7:1', 'tmdb__7__1__1']) {
      assert((await call('GET', `/dubtitle/${encodeURIComponent(key)}/raw.srt`)).raw.includes('Line 720'), key);
    }
    const scene = { contentKey: 'tt7', startMs: 60_000, endMs: 90_000, category: 'nudity' };
    await call('POST', '/scenes', { body: { ...scene, voterId: 'a' } });
    resetCounts();
    await call('POST', '/scenes', { body: { ...scene, voterId: 'a' } });
    assert.strictEqual(counts.put, 0);

    // ---- Redis, once it is connected: same behaviour, and the scenes saved earlier come along
    process.env.KV_REST_API_URL = 'https://redis.test';
    process.env.KV_REST_API_TOKEN = 'token';
    files.delete(_docName(_nameOf(ANNA)));
    await wholeRound('redis');
    await recentRound();
    resetCounts();
    assert.strictEqual((await call('GET', '/scenes?id=tt7')).body.segments.length, 1);
    await call('POST', '/scenes', { body: { ...scene, voterId: 'b' } });
    assert.strictEqual((await call('GET', '/scenes?id=tt7')).body.segments[0].votes, 2);
    await call('GET', '/scenes?id=tt404');
    const misses = counts.cdnMiss;
    await call('GET', '/scenes?id=tt404');
    assert.deepStrictEqual([counts.put, counts.cdnMiss], [0, misses], 'a title without scenes is looked up in the files once');
    await call('POST', '/scenes', { body: { ...scene, contentKey: 'tt404', voterId: 'b' } });
    assert.strictEqual((await call('GET', '/scenes?id=tt404')).body.segments.length, 1);

    console.log('ALL SYNC TESTS OK');
  } catch (e) {
    process.exitCode = 1;
    quiet(e);
  } finally {
    Date.now = realNow;
    console.error = quiet;
    server.close();
  }
});
