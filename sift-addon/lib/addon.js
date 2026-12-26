// Sift – Stremio/Nuvio subtitles & Dubtitle Hub addon. Zero dependencies; Node 18+.
const { cleanSubtitles } = require('./clean.js');
const { configurePage } = require('./configure.js');
const { homePage } = require('./home.js');
const { getCachedDubtitle, saveCachedDubtitle, getCommunityScenes, addCommunityScene } = require('./cache.js');
const { accountOf } = require('./account.js');
const { getSetup, putSetup, getPreviousSetup, deleteSetup, MAX_DATA_BYTES } = require('./setup.js');
const { getRecent, putRecent, deleteRecent, MAX_RECENT_BYTES } = require('./recent.js');
const {
  ALLOWED_SUB_HOSTS,
  resolveMediaIds,
  fetchAggregatedSubtitles,
  extractSubtitleFromZip,
} = require('./dubtitles.js');

const VERSION = '1.3.1';

const DEFAULT_CFG = {
  langs: ['eng'],
  levels: { mild: false, moderate: true, strong: true, blasphemy: false },
  custom: [], allow: [],
  style: 'full', mode: 'word', pad: 0.3,
  perLang: 6,             // higher default so CC/dubtitle candidates aren't truncated
  muteOnly: true,         // also offer an invisible "mute only" track
  preferDubtitles: true,  // float CC / HI / Dubtitle candidates first
  rawDubtitles: true,     // also offer raw (uncensored) CC/AI dubtitles for anime
  subdlKey: '',           // optional free SubDL API key
  wyzieKey: '',           // optional free Wyzie API key
};

const b64e = (s) => Buffer.from(s, 'utf8').toString('base64url');
const b64d = (s) => Buffer.from(s, 'base64url').toString('utf8');

function readCfg(seg) {
  if (!seg) return { ...DEFAULT_CFG };
  try {
    const c = JSON.parse(b64d(seg));
    return { ...DEFAULT_CFG, ...c, levels: { ...DEFAULT_CFG.levels, ...(c.levels || {}) } };
  } catch { return null; }
}

function manifest(cfg) {
  const levels = Object.entries(cfg.levels).filter(([, v]) => v).map(([k]) => k).join(', ');
  return {
    id: 'community.sift.profanity',
    version: VERSION,
    name: 'Sift',
    description: `Profanity-filtered subtitles & anime Dubtitle Hub (${cfg.langs.join(', ')} · ${levels || 'nothing'}). ` +
      'With Nuvio Sift (iPhone & Android TV), profanity is muted word-accurately on-device.',
    logo: 'https://raw.githubusercontent.com/twitter/twemoji/master/assets/72x72/1f507.png',
    resources: ['subtitles'],
    types: ['movie', 'series', 'anime', 'other'],
    idPrefixes: ['tt', 'kitsu', 'tmdb'],
    catalogs: [],
    behaviorHints: { configurable: true, configurationRequired: false },
  };
}

function decodeSubtitleBuffer(buf) {
  const unzipped = extractSubtitleFromZip(buf);
  const target = unzipped ? unzipped.buffer : buf;
  let text = new TextDecoder('utf-8').decode(target);
  if ((text.match(/\uFFFD/g) || []).length > 5) text = new TextDecoder('windows-1252').decode(target);
  return { text, name: unzipped ? unzipped.name : '' };
}

async function subtitles(cfg, base, type, id, extra) {
  const media = await resolveMediaIds(type, id);
  const [cached, list] = await Promise.all([
    getCachedDubtitle(media.cacheKeys),
    fetchAggregatedSubtitles(cfg, media, extra),
  ]);

  const out = [];

  // 1) Pin any shared cached AI dubtitle right at the top for English.
  if (cached && cfg.langs.includes('eng')) {
    const keyEnc = encodeURIComponent(cached.safeKey);
    out.push({
      id: `sift-cached-dub-clean-${cached.safeKey}`,
      url: `${base}/dubtitle/${keyEnc}/clean.srt`,
      lang: 'eng',
      label: `Sift · Cached Dubtitle (AI · ${cached.cueCount} lines)`,
    });
    if (cfg.rawDubtitles) {
      out.push({
        id: `sift-cached-dub-raw-${cached.safeKey}`,
        url: `${base}/dubtitle/${keyEnc}/raw.srt`,
        lang: 'eng',
        label: `Sift · Cached Dubtitle Raw (AI · ${cached.cueCount} lines)`,
      });
    }
  }

  // 2) Add aggregated upstream subtitles (CC/HI/Dubtitles ranked first).
  for (const lang of cfg.langs) {
    const limit = Math.max(1, Number(cfg.perLang) || 6);
    const picks = list.filter((s) => s.lang === lang && s.url).slice(0, limit);
    picks.forEach((s, i) => {
      const src = b64e(s.url);
      const isDubHint = s.dubScore >= 20 || s.hi;
      const providerTag = s.provider && s.provider !== 'OpenSubtitles' ? ` · ${s.provider}` : '';
      const ccTag = isDubHint ? ' · Dubtitle/CC' : '';
      const relSnippet = s.release && s.release.length > 3 && !/^\d+$/.test(s.release)
        ? ` (${s.release.slice(0, 36)})`
        : '';
      out.push({
        id: `sift-${lang}-${i + 1}`,
        url: `${base}/file/${src}/clean.srt`,
        lang,
        label: `Sift ${i + 1}${ccTag}${providerTag}${relSnippet}`,
      });
      if (cfg.rawDubtitles && isDubHint && i < 2) {
        out.push({
          id: `sift-${lang}-raw-${i + 1}`,
          url: `${base}/file/${src}/raw.srt`,
          lang,
          label: `Sift Dubtitle Raw${providerTag}${relSnippet}`,
        });
      }
      if (cfg.muteOnly && i === 0) {
        out.push({
          id: `sift-${lang}-mute`,
          url: `${base}/file/${src}/mute.srt`,
          lang,
          label: 'Sift – mute only (no text)',
        });
      }
    });
  }
  return { subtitles: out, cacheMaxAge: 3600 * 2 };
}

async function cleanFile(cfg, srcB64, variant) {
  const url = b64d(srcB64);
  const host = new URL(url).hostname;
  if (!ALLOWED_SUB_HOSTS.some((re) => re.test(host))) {
    throw Object.assign(new Error('host not allowed'), { status: 400 });
  }
  const r = await fetch(url, { headers: { 'user-agent': 'NuvioSift/' + VERSION } });
  if (!r.ok) throw Object.assign(new Error('upstream ' + r.status), { status: 502 });
  const buf = Buffer.from(await r.arrayBuffer());
  const { text, name } = decodeSubtitleBuffer(buf);
  if (variant === 'raw') return text;
  return cleanSubtitles(text, { ...cfg, muteOnly: variant === 'mute' }, name).srt;
}

async function readJsonBody(req, maxBytes = 700_000) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        // The rest is read and dropped, so the sender still gets to see the answer.
        chunks.length = 0;
        reject(Object.assign(new Error('payload too large'), { status: 413 }));
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(Object.assign(new Error('invalid json'), { status: 400 }));
      }
    });
    req.on('error', reject);
  });
}

function send(res, status, body, type = 'application/json; charset=utf-8', cache = 'public, max-age=21600') {
  res.writeHead(status, {
    'content-type': type,
    'access-control-allow-origin': '*',
    'access-control-allow-headers': '*',
    'access-control-allow-methods': 'GET, POST, OPTIONS',
    'cache-control': cache,
  });
  res.end(typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body));
}

// Account sync (/v1/setup). Only for the apps, so web pages get no access to it.
async function accountApi(req, res, path) {
  const reply = await (async () => {
    const userId = await accountOf(req);
    if (path === 'setup/previous' && req.method === 'GET') return getPreviousSetup(userId);
    if (path === 'setup/recent') {
      if (req.method === 'GET') return getRecent(userId, req.headers['if-none-match']);
      if (req.method === 'PUT') return putRecent(userId, await readJsonBody(req, MAX_RECENT_BYTES));
      return { status: 405, body: { error: 'not possible' } };
    }
    if (path !== 'setup') return { status: 404, body: { error: 'not found' } };
    if (req.method === 'GET') {
      return getSetup(userId, { knownTag: req.headers['if-none-match'], knownRevision: req.headers['x-setup-revision'] });
    }
    if (req.method === 'PUT') return putSetup(userId, await readJsonBody(req, MAX_DATA_BYTES));
    if (req.method === 'DELETE') {
      await deleteRecent(userId);
      return deleteSetup(userId);
    }
    return { status: 405, body: { error: 'not possible' } };
  })().catch((e) => {
    if (!e.status || e.status >= 500) console.error('account sync:', e.message);
    return { status: e.status || 500, body: { error: e.status ? e.message : 'something went wrong' } };
  });
  res.writeHead(reply.status, {
    'cache-control': 'private, no-store',
    ...(reply.tag ? { etag: reply.tag } : {}),
    ...(reply.body ? { 'content-type': 'application/json; charset=utf-8' } : {}),
  });
  res.end(reply.body ? JSON.stringify(reply.body) : undefined);
}

async function handler(req, res) {
  try {
    if (req.method === 'OPTIONS') return send(res, 204, '', 'text/plain', 'no-cache');
    const host = req.headers['x-forwarded-host'] || req.headers.host;
    const proto = req.headers['x-forwarded-proto'] || (/^(localhost|127\.|192\.168\.|10\.)/.test(host) ? 'http' : 'https');
    const origin = `${proto}://${host}`;
    const path = decodeURIComponent(new URL(req.url, origin).pathname);
    let parts = path.split('/').filter(Boolean);

    if (parts[0] === 'v1') return await accountApi(req, res, parts.slice(1).join('/'));

    // POST /dubtitle -> save/share an AI-generated dubtitle .srt into the Sift Dubtitle Cache.
    if (req.method === 'POST' && parts.length === 1 && parts[0] === 'dubtitle') {
      const body = await readJsonBody(req);
      const saved = await saveCachedDubtitle(body || {});
      return send(res, saved.status || 200, saved, 'application/json; charset=utf-8', 'no-cache');
    }

    // GET /scenes?id=... & POST /scenes -> Sift Flagship #3 Community Adult Scene Timestamps Hub.
    if (parts.length === 1 && parts[0] === 'scenes') {
      if (req.method === 'GET') {
        const idParam = new URL(req.url, origin).searchParams.get('id') || '';
        const data = await getCommunityScenes(idParam);
        return send(res, 200, data, 'application/json; charset=utf-8', 'public, max-age=300');
      }
      if (req.method === 'POST') {
        const body = await readJsonBody(req, 16_000);
        const senderIp = String(req.headers['x-forwarded-for'] || req.headers['x-real-ip'] || req.socket?.remoteAddress || '')
          .split(',')[0].trim();
        const saved = await addCommunityScene(body || {}, senderIp);
        return send(res, saved.status || 200, saved, 'application/json; charset=utf-8', 'no-cache');
      }
    }

    // optional leading config segment
    let cfgSeg = '';
    const known = ['manifest.json', 'configure', 'subtitles', 'file', 'dubtitle', 'scenes'];
    if (parts.length && !known.includes(parts[0])) { cfgSeg = parts.shift(); }
    const cfg = readCfg(cfgSeg);
    if (!cfg) return send(res, 400, { error: 'bad config' });
    const base = origin + (cfgSeg ? '/' + cfgSeg : '');

    if (!parts.length && !cfgSeg) return send(res, 200, homePage(origin), 'text/html; charset=utf-8', 'public, max-age=600');
    if (!parts.length || parts[0] === 'configure') return send(res, 200, configurePage(cfg, origin), 'text/html; charset=utf-8', 'no-cache');
    if (parts[0] === 'manifest.json') return send(res, 200, manifest(cfg), undefined, 'public, max-age=3600');
    if (parts[0] === 'subtitles' && parts.length >= 3) {
      const type = parts[1];
      const last = parts.slice(2).join('/').replace(/\.json$/, '');
      const [id, ...rest] = last.split('/');
      return send(res, 200, await subtitles(cfg, base, type, id, rest.join('/')));
    }
    if (parts[0] === 'file' && parts.length === 3) {
      const variant = parts[2].replace(/\.srt$/, '');
      const srt = await cleanFile(cfg, parts[1], variant);
      return send(res, 200, srt, 'application/x-subrip; charset=utf-8', 'public, max-age=86400');
    }
    if (parts[0] === 'dubtitle' && parts.length >= 2) {
      const key = parts[1].replace(/\.srt$/, '');
      const variant = (parts[2] || 'raw.srt').replace(/\.srt$/, '');
      const cached = await getCachedDubtitle([key, key.replace(/__/g, ':')]);
      if (!cached) return send(res, 404, { error: 'dubtitle not cached' }, 'application/json; charset=utf-8', 'no-cache');
      const srt = variant === 'clean' ? cleanSubtitles(cached.srt, cfg).srt : cached.srt;
      return send(res, 200, srt, 'application/x-subrip; charset=utf-8', 'public, max-age=3600');
    }
    return send(res, 404, { error: 'not found' });
  } catch (e) {
    console.error(e);
    return send(res, e.status || 500, { error: String(e.message || e) }, 'application/json; charset=utf-8', 'no-cache');
  }
}

module.exports = { handler, manifest, readCfg, DEFAULT_CFG, b64e };
