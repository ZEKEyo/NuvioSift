// Recent activity that follows an account: the source and subtitle last used for a show, the last
// played links and recent searches. A small encrypted list next to the saved setup (see setup.js).
//
//   GET /v1/setup/recent  -> 200 { tag, items } | 304 nothing new | 404 nothing saved
//   PUT /v1/setup/recent  <- { baseTag?, items }  (everything the device has)
//                         -> 200 { tag, items } | 409 another device saved just now | 413 | 429
//
// items: { "<kind>:<profile>:<name>": { at, v } }, v = null for something that was removed.
// The newest of two items wins, so there is nothing to ask and nothing to overwrite. The apps merge and
// trim by the same rules: sift-core/src/commonMain/kotlin/com/nuvio/sift/core/SiftRecent.kt.

const { load, store, nameOf, cleanTag } = require('./setup.js');
const { fail, removeDoc } = require('./store.js');

const LIMITS = { source: 100, subtitle: 100, search: 12, link: 20 }; // per profile
const REMOVED_LIMIT = 60;
const MAX_RECENT_BYTES = 2_000_000;
const MAX_ITEMS = 6_000;
const MAX_VALUE = 6_000;
// The free store allows 2,000 writes a month for everybody together, and setups need most of them.
const MAX_SAVES_PER_DAY = 15;
const DAY_MS = 24 * 60 * 60_000;
const KEY = /^(source|subtitle|search|link):(\d{1,3}):([^]{1,300})$/;

const recentName = (userId) => nameOf(`${userId}|recent`);

function cleanItems(sent, now) {
  if (!sent || typeof sent !== 'object' || Array.isArray(sent)) throw fail('items are missing', 400);
  const entries = Object.entries(sent);
  if (entries.length > MAX_ITEMS) throw fail('too many items', 413);
  const items = {};
  for (const [key, item] of entries) {
    const at = Number(item?.at);
    const v = item?.v ?? null;
    if (!KEY.test(key) || !Number.isSafeInteger(at) || at < 1 || (v !== null && (typeof v !== 'string' || v.length > MAX_VALUE))) continue;
    items[key] = { at: Math.min(at, now), v }; // a clock that is ahead must not win for ever
  }
  return items;
}

const newer = (a, b) => (!a || b.at > a.at || (b.at === a.at && (b.v || '') > (a.v || '')) ? b : a);

function merge(a, b) {
  const all = { ...a };
  for (const [key, item] of Object.entries(b)) all[key] = newer(all[key], item);
  return all;
}

function trim(items, now) {
  const groups = new Map();
  for (const entry of Object.entries(items)) {
    const [key, { at, v }] = entry;
    const [, kind, profile] = KEY.exec(key);
    if (v === null ? now - at >= 60 * DAY_MS : kind === 'link' && now - at >= 7 * DAY_MS) continue;
    const group = `${kind}:${profile}:${v === null}`;
    if (!groups.has(group)) groups.set(group, { limit: v === null ? REMOVED_LIMIT : LIMITS[kind], entries: [] });
    groups.get(group).entries.push(entry);
  }
  return Object.fromEntries([...groups.values()].flatMap(({ limit, entries }) =>
    entries.sort(([ka, a], [kb, b]) => b.at - a.at || (ka < kb ? -1 : 1)).slice(0, limit)));
}

const same = (a, b) => {
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every((key) => b[key] && a[key].at === b[key].at && a[key].v === b[key].v);
};

async function getRecent(userId, knownTag) {
  const found = await load(recentName(userId), cleanTag(knownTag));
  if (found.status === 'none') return { status: 404, body: { error: 'nothing saved' } };
  if (found.status === 'same') return { status: 304, tag: found.etag };
  return { status: 200, tag: found.etag, body: { tag: found.etag, items: found.record.items } };
}

async function putRecent(userId, body) {
  const now = Date.now();
  const sent = cleanItems(body?.items, now);
  const name = recentName(userId);
  const found = await load(name);
  const current = found.record || null;
  const items = trim(merge(current?.items || {}, sent), now);
  if (current && same(current.items, items)) return { status: 200, tag: found.etag, body: { tag: found.etag, items } };

  const saves = (current?.saves || []).filter((at) => at > now - DAY_MS && at <= now);
  if (saves.length >= MAX_SAVES_PER_DAY) return { status: 429, body: { error: 'too many saves today' } };
  const record = { items, saves: [...saves, now] };
  let tag = await store(name, found.etag || null, record);
  // The CDN's copy can be a minute old. The device sends everything it knows, so if it saw a newer copy
  // than that, saving over exactly that one loses nothing.
  const baseTag = cleanTag(body.baseTag);
  if (!tag && baseTag && baseTag !== found.etag) tag = await store(name, baseTag, record);
  if (!tag) return { status: 409, body: { error: 'another device saved just now' } };
  return { status: 200, tag, body: { tag, items } };
}

const deleteRecent = (userId) => removeDoc(`setup/${recentName(userId)}.bin`);

module.exports = { getRecent, putRecent, deleteRecent, MAX_RECENT_BYTES };
