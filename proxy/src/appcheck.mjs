/**
 * Firebase App Check in the price proxy: a request is answered only when it carries, in the X-Firebase-AppCheck
 * header, a token Firebase gave an app of the project. The token is a JWT signed (RS256) with one of the keys
 * Firebase publishes at JWKS_URL; it is good when it is signed with one of those keys, was issued for the project
 * (iss, aud), names the app (sub) and has not expired (exp).
 * https://firebase.google.com/docs/app-check/custom-resource-backend
 */

/** The header the app sends its App Check token in. */
export const HEADER = 'x-firebase-appcheck';

/** Where Firebase publishes the keys App Check tokens are signed with. */
export const JWKS_URL = 'https://firebaseappcheck.googleapis.com/v1/jwks';

/** How long Firebase's keys are kept: Firebase asks for at most 6 hours. */
export const KEYS_MS = 6 * 60 * 60 * 1000;

/** Firebase's keys are asked for at most once a minute, whatever tokens come and whether Firebase answers. */
export const RETRY_MS = 60 * 1000;

/** Longer than any App Check token; a longer header is refused unread. */
export const MAX_TOKEN = 4096;

/** check(): the token is good. */
export const OK = 'ok';

/** check(): no token, or not a good one. */
export const BAD = 'bad';

/** check(): the token cannot be checked now, Firebase's keys could not be had. */
export const UNAVAILABLE = 'unavailable';

const ISSUER = 'https://firebaseappcheck.googleapis.com/';
const PROJECT_NUMBER = /^[0-9]{1,20}$/;
const PART = /^[A-Za-z0-9_-]+$/;
const RSA = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };

/** The Firebase project number of [env] (FIREBASE_PROJECT_NUMBER), or null when it is not set or not a number. */
export function projectNumberOf(env) {
  const value = env ? env.FIREBASE_PROJECT_NUMBER : undefined;
  if (typeof value === 'number' && Number.isSafeInteger(value) && value >= 0) return String(value);
  return typeof value === 'string' && PROJECT_NUMBER.test(value) ? value : null;
}

/**
 * Checks App Check tokens. [fetcher] asks Firebase for its keys; [now] gives the time in ms. check(token, project)
 * gives OK, BAD or UNAVAILABLE; only a token whose header and claims are right makes it ask for keys.
 */
export function appCheck(fetcher, now) {
  let keys = null;
  let loadedAt = -Infinity;
  let triedAt = -Infinity;
  let loading = null;

  const fresh = () => keys !== null && now() - loadedAt < KEYS_MS;

  async function load() {
    triedAt = now();
    try {
      const response = await fetcher(JWKS_URL, { headers: { accept: 'application/json' } });
      if (!response.ok) return;
      const published = await keysOf(await response.json());
      if (published.size === 0) return;
      keys = published;
      loadedAt = now();
    } catch (failure) {
      // The keys kept stay as they were.
    }
  }

  async function keyFor(kid) {
    if (fresh() && keys.has(kid)) return keys.get(kid);
    if (loading === null && now() - triedAt >= RETRY_MS) {
      loading = load().finally(() => {
        loading = null;
      });
    }
    if (loading !== null) await loading;
    if (!fresh()) return UNAVAILABLE;
    return keys.get(kid) ?? null;
  }

  return {
    async check(token, project) {
      const parts = partsOf(token);
      if (parts === null) return BAD;
      const header = objectOf(parts[0]);
      if (header === null || header.alg !== 'RS256' || header.typ !== 'JWT' || typeof header.kid !== 'string') {
        return BAD;
      }
      if (!claimsGood(objectOf(parts[1]), project, now())) return BAD;
      const key = await keyFor(header.kid);
      if (key === UNAVAILABLE) return UNAVAILABLE;
      if (key === null) return BAD;
      const signed = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
      try {
        return (await crypto.subtle.verify(RSA, key, bytesOf(parts[2]), signed)) ? OK : BAD;
      } catch (failure) {
        return BAD;
      }
    },
  };
}

/** The three parts of [token], or null when it is not a JWT of a sensible length. */
function partsOf(token) {
  if (typeof token !== 'string' || token.length > MAX_TOKEN) return null;
  const parts = token.split('.');
  return parts.length === 3 && parts.every((part) => PART.test(part)) ? parts : null;
}

/** Whether [claims] are of a token for [project], naming the app it was given to, not expired at [nowMs]. */
function claimsGood(claims, project, nowMs) {
  return claims !== null
    && claims.iss === ISSUER + project
    && Array.isArray(claims.aud) && claims.aud.includes(`projects/${project}`)
    && typeof claims.exp === 'number' && claims.exp * 1000 > nowMs
    && typeof claims.sub === 'string' && claims.sub.length > 0;
}

/** The JSON object [part] encodes, or null. */
function objectOf(part) {
  try {
    const value = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytesOf(part)));
    return value !== null && typeof value === 'object' ? value : null;
  } catch (failure) {
    return null;
  }
}

/** The bytes of base64url [part]; throws when it is not base64url. */
function bytesOf(part) {
  const base64 = part.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (part.length % 4)) % 4);
  return Uint8Array.from(atob(base64), (char) => char.charCodeAt(0));
}

/** Firebase's RS256 signing keys in [body] (a JWK set) by key id; keys of any other kind are left out. */
async function keysOf(body) {
  const found = new Map();
  if (body === null || typeof body !== 'object' || !Array.isArray(body.keys)) return found;
  for (const jwk of body.keys) {
    if (jwk === null || typeof jwk !== 'object' || jwk.kty !== 'RSA' || typeof jwk.kid !== 'string') continue;
    if ((jwk.alg !== undefined && jwk.alg !== 'RS256') || (jwk.use !== undefined && jwk.use !== 'sig')) continue;
    if (![jwk.n, jwk.e].every((value) => typeof value === 'string' && PART.test(value))) continue;
    try {
      const key = { kty: 'RSA', n: jwk.n, e: jwk.e, alg: 'RS256', ext: true };
      found.set(jwk.kid, await crypto.subtle.importKey('jwk', key, RSA, false, ['verify']));
    } catch (failure) {
      // Not a key that can be used.
    }
  }
  return found;
}
