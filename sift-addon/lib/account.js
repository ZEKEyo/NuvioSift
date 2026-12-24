// Who is asking: checks the Nuvio sign-in that the apps send along. Nothing about it is stored.
//
// Nuvio signs its tokens with a key whose public half anybody can read, so the check happens here
// and costs Nuvio's servers nothing. Tokens signed the older way (a shared secret) can only be
// checked by Nuvio itself; those are asked for, and the answer is kept for a few minutes.

const crypto = require('crypto');

const NUVIO_AUTH = 'https://api.nuvio.tv/auth/v1';
const KEYS_FOR_MS = 60 * 60_000;
const RETRY_KEYS_AFTER_MS = 60_000;
const ANSWER_FOR_MS = 10 * 60_000;
const MAX_ANSWERS = 500;
const CLOCK_SLACK_MS = 30_000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const HASHES = { ES256: 'sha256', RS256: 'sha256', EdDSA: null };

let keys = { byId: new Map(), readAt: 0, triedAt: 0 };
const answers = new Map(); // sha256(token) -> { userId, until }

const signInAgain = () => Object.assign(new Error('sign in again'), { status: 401 });
const unreachable = () => Object.assign(new Error('the Nuvio sign-in service cannot be reached'), { status: 503 });

async function signingKey(id) {
  const now = Date.now();
  const fresh = now - keys.readAt < KEYS_FOR_MS;
  if (keys.byId.has(id) && fresh) return keys.byId.get(id);
  if (now - keys.triedAt >= RETRY_KEYS_AFTER_MS) {
    keys.triedAt = now;
    try {
      const res = await fetch(`${NUVIO_AUTH}/.well-known/jwks.json`, { signal: AbortSignal.timeout(8_000) });
      if (!res.ok) throw new Error(`status ${res.status}`);
      const byId = new Map();
      for (const jwk of (await res.json()).keys || []) {
        if (jwk.kid && jwk.alg in HASHES) byId.set(jwk.kid, { alg: jwk.alg, key: crypto.createPublicKey({ key: jwk, format: 'jwk' }) });
      }
      keys = { byId, readAt: now, triedAt: now };
    } catch (e) {
      console.warn('sign-in keys could not be read:', e.message);
    }
  }
  if (keys.byId.has(id)) return keys.byId.get(id); // an older copy still beats turning people away
  if (!keys.readAt) throw unreachable();
  return null;
}

async function askNuvio(token, apikey) {
  const id = crypto.createHash('sha256').update(token).digest('hex');
  const known = answers.get(id);
  if (known && known.until > Date.now()) return known.userId;
  let res;
  try {
    res = await fetch(`${NUVIO_AUTH}/user`, {
      headers: { authorization: `Bearer ${token}`, ...(apikey ? { apikey } : {}) },
      signal: AbortSignal.timeout(8_000),
    });
  } catch {
    throw unreachable();
  }
  if (res.status >= 500 || res.status === 429) throw unreachable();
  if (!res.ok) throw signInAgain();
  const userId = (await res.json().catch(() => ({}))).id;
  if (answers.size >= MAX_ANSWERS) answers.delete(answers.keys().next().value);
  answers.set(id, { userId, until: Date.now() + ANSWER_FOR_MS });
  return userId;
}

/** The Nuvio user id behind a request, or an error with status 401 (sign in again) or 503 (try later). */
async function accountOf(req) {
  const token = /^Bearer ([\w-]+\.[\w-]+\.[\w-]+)$/i.exec(req.headers.authorization || '')?.[1];
  if (!token || token.length > 8192) throw signInAgain();
  const [head, body, signature] = token.split('.');
  let header, claims;
  try {
    header = JSON.parse(Buffer.from(head, 'base64url').toString('utf8'));
    claims = JSON.parse(Buffer.from(body, 'base64url').toString('utf8'));
  } catch {
    throw signInAgain();
  }
  const signedIn = claims && UUID.test(claims.sub || '') && claims.role === 'authenticated' && claims.is_anonymous !== true;
  if (!signedIn || !(claims.exp * 1000 > Date.now() - CLOCK_SLACK_MS)) throw signInAgain();

  if (header.alg in HASHES) {
    const signer = await signingKey(String(header.kid || ''));
    const valid = signer && signer.alg === header.alg && crypto.verify(
      HASHES[signer.alg],
      Buffer.from(`${head}.${body}`),
      { key: signer.key, dsaEncoding: 'ieee-p1363' },
      Buffer.from(signature, 'base64url'),
    );
    if (!valid) throw signInAgain();
  } else if ((await askNuvio(token, String(req.headers.apikey || '').slice(0, 2048))) !== claims.sub) {
    throw signInAgain();
  }
  return claims.sub.toLowerCase();
}

module.exports = {
  accountOf,
  _forget() {
    keys = { byId: new Map(), readAt: 0, triedAt: 0 };
    answers.clear();
  },
};
