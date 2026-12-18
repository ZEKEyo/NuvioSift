// Offline end-to-end test: stubs upstream addons, starts the server, verifies profanity cleaning,
// CC/Dubtitle ranking, raw dubtitle route, shared AI Dubtitle Cache (POST + GET /dubtitle),
// scene hub voting and the home page.
const assert = require('assert');
const http = require('http');

const SRT = '1\n00:00:01,000 --> 00:00:04,000\nWhat the fuck is this?\n\n2\n00:00:05,000 --> 00:00:07,000\nHello there.\n\n3\n00:00:08,000 --> 00:00:10,000\n<i>Holy shit,</i> you bastard!\n';
const AI_DUB_SRT = Array.from({ length: 18 }, (_, i) => {
  const s = String(i * 3).padStart(2, '0');
  const e = String(i * 3 + 2).padStart(2, '0');
  return `${i + 1}\n00:00:${s},000 --> 00:00:${e},000\nHey Gon, watch out for Killua on line ${i + 1}!\n`;
}).join('\n');

globalThis.fetch = async (url) => {
  url = String(url);
  if (url.startsWith('https://opensubtitles-v3.strem.io/subtitles/series/tt0903747%3A1%3A1')) {
    return {
      ok: true,
      json: async () => ({
        subtitles: [
          { id: '1', url: 'https://subs5.strem.io/en/download/x/1', lang: 'eng' },
          { id: '2-cc', url: 'https://subs5.strem.io/en/download/x/2_sdh_cc', lang: 'eng' },
          { id: '3', url: 'https://subs5.strem.io/x/3', lang: 'spa' },
        ],
      }),
    };
  }
  if (url.startsWith('https://subs5.strem.io/')) {
    return { ok: true, arrayBuffer: async () => Buffer.from(SRT) };
  }
  throw new Error('unexpected ' + url);
};

const { handler, b64e } = require('./lib/addon.js');
const srv = http.createServer(handler).listen(0, async () => {
  try {
    const base = `http://localhost:${srv.address().port}`;
    const req = (method, p, body) =>
      new Promise((res, rej) => {
        const u = new URL(base + p);
        const r = http.request(
          { hostname: u.hostname, port: u.port, path: u.pathname + u.search, method, headers: body ? { 'content-type': 'application/json' } : {} },
          (resp) => {
            let d = '';
            resp.on('data', (c) => (d += c));
            resp.on('end', () => res({ status: resp.statusCode, body: d }));
          },
        );
        r.on('error', rej);
        if (body) r.write(JSON.stringify(body));
        r.end();
      });

    const m = JSON.parse((await req('GET', '/manifest.json')).body);
    assert.deepStrictEqual(m.resources, ['subtitles']);

    // 1) Subtitles endpoint floats CC/SDH candidate #2 ahead of #1 and offers clean/raw/mute.
    const cfg = b64e(JSON.stringify({ langs: ['eng'], style: 'first' }));
    const s = JSON.parse((await req('GET', `/${cfg}/subtitles/series/tt0903747:1:1/filename=x.mkv.json`)).body);
    console.log('Subtitles:', s.subtitles.map((x) => x.label));
    assert(s.subtitles[0].label.includes('Dubtitle/CC'), 'Expected CC track floated first');
    const clean = await req('GET', new URL(s.subtitles[0].url).pathname);
    assert(!/fuck|shit|bastard/i.test(clean.body), 'Expected profanity censored');
    const rawEntry = s.subtitles.find((x) => x.url.endsWith('/raw.srt'));
    assert(rawEntry, 'Expected raw dubtitle variant');
    const raw = await req('GET', new URL(rawEntry.url).pathname);
    assert(raw.body.includes('What the fuck'), 'Expected raw variant uncensored');

    // 2) SSRF host guard still blocks private IPs.
    assert.strictEqual((await req('GET', `/file/${b64e('http://169.254.169.254/x')}/clean.srt`)).status, 400);

    // 3) Shared AI Dubtitle Cache: POST /dubtitle -> shows up #1 in /subtitles and serves clean/raw!
    const postRes = await req('POST', '/dubtitle', {
      contentKey: 'tt0903747:1:1',
      altKeys: ['kitsu:9999:1'],
      srt: AI_DUB_SRT,
      cueCount: 18,
      wordCount: 144,
    });
    assert.strictEqual(postRes.status, 200);
    const sAfter = JSON.parse((await req('GET', `/${cfg}/subtitles/series/tt0903747:1:1.json`)).body);
    assert(sAfter.subtitles[0].label.includes('Cached Dubtitle (AI'), 'Expected cached AI dubtitle pinned #1');
    const cachedRaw = await req('GET', new URL(sAfter.subtitles[1].url).pathname);
    assert(cachedRaw.body.includes('Hey Gon, watch out for Killua'), 'Expected cached AI dubtitle content');

    // 4) Scene hub: one vote per device. A repeat sync from the same device adds no vote;
    //    another device's matching flag does. Voter hashes are never sent back.
    const scene = { contentKey: 'tt0111161', startMs: 600_000, endMs: 630_000, category: 'sex' };
    assert.strictEqual((await req('POST', '/scenes', { ...scene, voterId: 'pc-1' })).status, 200);
    const again = JSON.parse((await req('POST', '/scenes', { ...scene, startMs: 601_000, voterId: 'pc-1' })).body);
    assert.strictEqual(again.alreadyVoted, true, 'Expected repeat sync from the same device to be ignored');
    await req('POST', '/scenes', { ...scene, startMs: 602_000, voterId: 'phone-2' });
    const hub = JSON.parse((await req('GET', '/scenes?id=tt0111161')).body);
    assert.strictEqual(hub.segments.length, 1);
    assert.strictEqual(hub.segments[0].votes, 2, 'Expected exactly two votes from two devices');
    assert(!('voters' in hub.segments[0]), 'Expected voter hashes hidden');
    // Without a voter id, the sender's IP is the voter (both requests here come from localhost).
    const other = { contentKey: 'tt0111161', startMs: 900_000, endMs: 930_000 };
    await req('POST', '/scenes', other);
    const ipAgain = JSON.parse((await req('POST', '/scenes', other)).body);
    assert.strictEqual(ipAgain.alreadyVoted, true, 'Expected same IP to vote once');

    // 5) Home page names scene skipping and links this repo.
    const home = (await req('GET', '/')).body;
    assert(home.includes('Scene Skipping') && !/Parallel Streaming/i.test(home), 'Expected the real feature names');
    assert(!home.includes('NuvioMobile-Sift') && !home.includes('NuvioTV-Sift'), 'Expected no links to old repos');

    assert((await req('GET', '/configure')).body.includes('SubDL'));
    console.log('ALL SIFT-ADDON TESTS OK');
  } finally {
    srv.close();
  }
});
