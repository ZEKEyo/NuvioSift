// What Sift apps share with each other: AI captions of a title, and the times of its adult scenes.
// Kept in the free stores of store.js, so writes are few: a title's captions are saved in big steps
// (not every few lines), and its other names only point to the one saved copy.

const crypto = require('crypto');
const { readFile, writeFile, readDoc, writeDoc, _memFiles } = require('./store.js');

const MAX_SRT_BYTES = 600_000;
const MIN_CUES = 15;
const CAPTION_STEP_MS = 15 * 60_000;

function sanitizeKey(key) {
  if (!key || typeof key !== 'string') return null;
  const norm = key.trim().toLowerCase().replace(/[^a-z0-9:_-]/g, '_');
  if (!norm || norm.length > 120) return null;
  return norm.replace(/:/g, '__');
}

function countSrtCues(srt) {
  if (typeof srt !== 'string') return 0;
  const matches = srt.match(/\d{2}:\d{2}:\d{2}[,.]\d{3}\s*-->\s*\d{2}:\d{2}:\d{2}[,.]\d{3}/g);
  return matches ? matches.length : 0;
}

const parse = (body) => {
  try { return JSON.parse(body.toString('utf8')); } catch { return null; }
};

const captionFile = (safe) => `dubtitles/${safe}.json`;

/** The captions saved under a name, following a pointer to the title's main name. */
async function readCaptions(safe) {
  let file = await readFile(captionFile(safe));
  let entry = file.status === 'found' ? parse(file.body) : null;
  if (entry?.sameAs) {
    safe = entry.sameAs;
    file = await readFile(captionFile(safe));
    entry = file.status === 'found' ? parse(file.body) : null;
  }
  return entry && typeof entry.srt === 'string' && entry.srt.length > 0 ? { ...entry, safeKey: safe, etag: file.etag } : null;
}

const safeKeys = (keys) => Array.from(new Set((keys || []).map(sanitizeKey).filter(Boolean)));

async function getCachedDubtitle(keys) {
  const found = await Promise.all(safeKeys(keys).map((safe) => readCaptions(safe).catch((e) => {
    console.warn('caption cache read failed:', e.message);
    return null;
  })));
  return found.find(Boolean) || null;
}

async function saveCachedDubtitle({ contentKey, altKeys = [], srt, cueCount, wordCount = 0, durationMs = 0, final = false }) {
  const primary = sanitizeKey(contentKey);
  if (!primary) return { ok: false, status: 400, error: 'invalid contentKey' };
  if (typeof srt !== 'string' || !srt.trim()) return { ok: false, status: 400, error: 'empty srt' };
  if (Buffer.byteLength(srt, 'utf8') > MAX_SRT_BYTES) return { ok: false, status: 413, error: 'srt too large' };

  const actualCues = countSrtCues(srt);
  if (actualCues < MIN_CUES) {
    return { ok: false, status: 400, error: `too few cues (${actualCues} < ${MIN_CUES})` };
  }

  const names = safeKeys([contentKey, ...(Array.isArray(altKeys) ? altKeys.slice(0, 6) : [])]);
  const copies = await Promise.all(names.map(readCaptions)); // a failed read must not look like "nothing saved"
  const existing = copies.filter(Boolean).sort((a, b) => (b.cueCount || 0) - (a.cueCount || 0))[0] || null;
  if (existing) {
    // Apps send the captions again and again while they grow. Each save counts, so take the big steps only.
    const known = existing.cueCount || 0;
    const recent = Date.now() - Date.parse(existing.updatedAt || 0) < CAPTION_STEP_MS;
    if (actualCues <= known || (recent && !final && actualCues < known * 2)) {
      return { ok: true, status: 200, keptExisting: true, cueCount: known };
    }
  }

  const main = existing ? existing.safeKey : primary;
  const payload = {
    contentKey,
    cueCount: actualCues,
    wordCount: Number(wordCount) || 0,
    durationMs: Number(durationMs) || 0,
    updatedAt: new Date(Date.now()).toISOString(),
    srt,
  };
  const saved = await writeFile(captionFile(main), JSON.stringify(payload), { ifMatch: existing?.etag, onlyNew: !existing });
  if (saved.status === 'conflict') return { ok: true, status: 200, keptExisting: true, cueCount: existing?.cueCount || 0 };
  for (let i = 0; i < names.length; i++) {
    if (names[i] !== main && copies[i]?.safeKey !== main) {
      await writeFile(captionFile(names[i]), JSON.stringify({ sameAs: main }));
    }
  }
  return { ok: true, status: 200, saved: true, cueCount: payload.cueCount, keys: names };
}

const MAX_SCENES_PER_TITLE = 40;
const VALID_SCENE_CATEGORIES = new Set(['nudity', 'sex', 'intimate']);

async function getCommunityScenes(contentKey) {
  const safe = sanitizeKey(contentKey);
  if (!safe) return { contentKey: '', segments: [] };
  const { segments } = await readScenes(safe);
  // Voter hashes stay on the server.
  return { contentKey, segments: segments.map(({ voters, ...seg }) => seg) };
}

const MAX_VOTERS_PER_SCENE = 200;

// One vote per device: a hash of the app's voter id, or of the sender's IP when the app sends none.
// The raw id or IP is never stored.
function voterHash(voter) {
  const raw = typeof voter === 'string' ? voter.trim().slice(0, 200) : '';
  if (!raw) return null;
  const salt = process.env.SCENE_VOTER_SALT || 'nuvio-sift-scene-hub';
  return crypto.createHash('sha256').update(`${salt}:${raw}`).digest('hex').slice(0, 16);
}

const sceneDoc = (safe) => `scenes/${safe}.json`;

/** Throws when the store can't be reached: saving on top of "no scenes" would wipe the title's list. */
async function readScenes(safe) {
  const doc = await readDoc(sceneDoc(safe), { orFile: true });
  const entry = doc.status === 'found' ? parse(doc.body) : null;
  return { etag: doc.etag || null, segments: Array.isArray(entry?.segments) ? entry.segments : [] };
}

async function addCommunityScene({ contentKey, startMs, endMs, category = 'sex', note = null, voterId = null }, senderIp = null) {
  const safe = sanitizeKey(contentKey);
  if (!safe) return { ok: false, status: 400, error: 'invalid contentKey' };
  const s = Math.round(Number(startMs));
  const e = Math.round(Number(endMs));
  if (!Number.isFinite(s) || !Number.isFinite(e) || s < 0 || e <= s + 2000 || e - s > 1800_000) {
    return { ok: false, status: 400, error: 'invalid scene timestamps' };
  }
  const cat = VALID_SCENE_CATEGORIES.has(String(category || '').toLowerCase())
    ? String(category).toLowerCase()
    : 'sex';
  const cleanNote = typeof note === 'string' ? note.trim().slice(0, 120) : null;

  const voter = voterHash(voterId) || voterHash(senderIp);
  const { etag, segments: list } = await readScenes(safe);

  // A submission within ±8 s of a known scene is a vote for it. Each device votes once per scene,
  // so a PC that syncs the same scenes again doesn't add votes.
  let merged = false;
  for (let i = 0; i < list.length; i++) {
    const cur = list[i];
    if (Math.abs(cur.startMs - s) <= 8000 && Math.abs(cur.endMs - e) <= 8000) {
      const voters = Array.isArray(cur.voters) ? cur.voters : [];
      if (voter && voters.includes(voter)) {
        return { ok: true, status: 200, saved: false, alreadyVoted: true, count: list.length };
      }
      const votes = (Number(cur.votes) || 1) + 1;
      list[i] = {
        ...cur,
        startMs: Math.round((cur.startMs * (votes - 1) + s) / votes),
        endMs: Math.round((cur.endMs * (votes - 1) + e) / votes),
        votes,
        confidence: Math.min(0.99, 0.85 + votes * 0.03),
        voters: voter ? [...voters, voter].slice(-MAX_VOTERS_PER_SCENE) : voters,
      };
      merged = true;
      break;
    }
  }
  if (!merged) {
    if (list.length >= MAX_SCENES_PER_TITLE) {
      return { ok: false, status: 429, error: 'max scenes reached for title' };
    }
    list.push({
      id: `com_${Math.floor(s / 1000)}_${Math.floor(e / 1000)}`,
      startMs: s,
      endMs: e,
      category: cat,
      source: 'community',
      confidence: 0.88,
      note: cleanNote || undefined,
      votes: 1,
      voters: voter ? [voter] : [],
    });
  }
  list.sort((a, b) => a.startMs - b.startMs);
  const payload = { contentKey, updatedAt: new Date().toISOString(), segments: list };
  if (!(await writeDoc(sceneDoc(safe), JSON.stringify(payload), etag))) {
    return { ok: false, status: 409, error: 'somebody else just changed this title, try again in a minute' };
  }
  return { ok: true, status: 200, saved: true, count: list.length, segments: list.map(({ voters, ...seg }) => seg) };
}

module.exports = {
  getCachedDubtitle,
  saveCachedDubtitle,
  getCommunityScenes,
  addCommunityScene,
  sanitizeKey,
  countSrtCues,
  _memFiles,
};
