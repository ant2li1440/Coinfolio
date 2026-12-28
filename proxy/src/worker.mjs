/**
 * Coinfolio's price proxy, a Cloudflare Worker: the app asks it instead of CoinGecko, and it asks CoinGecko about a
 * coin at most once a minute per place it keeps rows in, however many phones ask.
 *
 * GET /v1/markets?ids=bitcoin,ethereum answers like CoinGecko's /coins/markets?vs_currency=usd: a JSON array with one
 * row per coin CoinGecko priced, in the order asked, with only the fields the app reads (id, current_price,
 * market_cap_rank, price_change_percentage_24h, last_updated, image, circulating_supply). A coin CoinGecko does not know is left out,
 * never given a price. Each coin's row is kept for TTL_SECONDS; the coins without a kept row are asked from CoinGecko
 * in one request. When CoinGecko fails, the answer is an error (502), not a partial list, so the app turns to
 * CoinGecko itself and its other sources.
 *
 * Rows are kept in the memory of the Worker's instance and in the Cache API of the Cloudflare location. The Cache API
 * works only when the Worker runs on its own domain or route; on a *.workers.dev address it keeps nothing, and only
 * the instance's memory is shared, by the requests the same instance answers.
 *
 * Only the app is answered: a request needs a good Firebase App Check token of the project FIREBASE_PROJECT_NUMBER
 * (see appcheck.mjs), or it is refused (401) before anything else is done. Without FIREBASE_PROJECT_NUMBER the
 * Worker answers nothing (503); when Firebase's keys cannot be had, nothing either (503).
 */

import { HEADER, OK, UNAVAILABLE, appCheck, projectNumberOf } from './appcheck.mjs';

/** How long a coin's row is kept before CoinGecko is asked again. */
export const TTL_SECONDS = 60;

/** The most coins in one request: one page of CoinGecko's /coins/markets. */
export const MAX_IDS = 250;

/** The most rows kept in an instance's memory; past it the expired ones are dropped, then all. */
export const MEMORY_ROWS = 5000;

/** A coin id as the app accepts it (Portfolio.validCoinId). */
const COIN_ID = /^[a-z0-9][a-z0-9._-]{0,127}$/;

/** The fields of a CoinGecko row the app reads; nothing else is kept or passed on. */
const FIELDS = [
  'id', 'current_price', 'market_cap_rank', 'price_change_percentage_24h', 'last_updated', 'image', 'circulating_supply',
];

const UPSTREAM = 'https://api.coingecko.com/api/v3/coins/markets';

/** Where a coin's row is kept in the Cache API; only a key, never fetched. */
const CACHE_ROOT = 'https://coinfolio-price-proxy.cache/markets/';

const TTL_MS = TTL_SECONDS * 1000;

/** The rows this instance keeps between requests. */
const MEMORY = new Map();

/** The App Check of this instance, with the Firebase keys it keeps. */
const APP_CHECK = appCheck((url, init) => fetch(url, init), Date.now);

export default {
  async fetch(request, env, context) {
    return handle(request, env, {
      fetch: (url, init) => fetch(url, init),
      rows: keptRows(MEMORY, caches.default, Date.now),
      keep: (promise) => context.waitUntil(promise),
      appCheck: APP_CHECK,
    });
  },
};

/**
 * Answers [request]. [tools]: fetch (to CoinGecko), rows (where rows are kept, see keptRows), keep (lets keeping a
 * row finish after the answer), appCheck (checks App Check tokens, see appcheck.mjs). [env]: FIREBASE_PROJECT_NUMBER,
 * the Firebase project whose app is answered; COINGECKO_API_KEY, optional, a CoinGecko demo key sent with each
 * request.
 */
export async function handle(request, env, tools) {
  const url = new URL(request.url);
  if (request.method !== 'GET') return error(405, 'method');
  if (url.pathname !== '/v1/markets') return error(404, 'path');
  const project = projectNumberOf(env);
  if (project === null) return error(503, 'app-check-unset');
  const verdict = await tools.appCheck.check(request.headers.get(HEADER), project);
  if (verdict === UNAVAILABLE) return error(503, 'app-check-keys');
  if (verdict !== OK) return error(401, 'app-check');
  const ids = coinIds(url.searchParams.get('ids'));
  if (ids === null) return error(400, 'ids');
  const rows = new Map();
  const missing = [];
  for (const id of ids) {
    const kept = await tools.rows.get(id);
    if (kept) rows.set(id, kept.row);
    else missing.push(id);
  }
  if (missing.length > 0) {
    let fresh;
    try {
      fresh = await upstream(missing, env, tools.fetch);
    } catch (failure) {
      return error(502, 'upstream');
    }
    for (const id of missing) {
      const row = fresh.get(id) ?? null;
      rows.set(id, row);
      tools.keep(tools.rows.put(id, row));
    }
  }
  return json(200, ids.map((id) => rows.get(id)).filter((row) => row !== null));
}

/** The coins of [raw] ("a,b,c"), each once, in order; null when one is not a coin id, or none, or too many. */
export function coinIds(raw) {
  if (typeof raw !== 'string' || raw.length === 0) return null;
  const ids = [...new Set(raw.split(','))];
  if (ids.length > MAX_IDS || !ids.every((id) => COIN_ID.test(id))) return null;
  return ids;
}

/** CoinGecko's rows for [ids] by id, only the app's fields; throws when CoinGecko fails or answers nonsense. */
async function upstream(ids, env, fetcher) {
  const url = `${UPSTREAM}?vs_currency=usd&ids=${encodeURIComponent(ids.join(','))}`
    + '&order=market_cap_desc&per_page=250&page=1&sparkline=false';
  const headers = { accept: 'application/json' };
  if (env && env.COINGECKO_API_KEY) headers['x-cg-demo-api-key'] = env.COINGECKO_API_KEY;
  const response = await fetcher(url, { headers });
  if (!response.ok) throw new Error(`CoinGecko answered ${response.status}`);
  return rowsOf(await response.json(), ids);
}

/** The rows of CoinGecko's answer [body] for the coins of [ids]; throws on a row that is not one of them. */
export function rowsOf(body, ids) {
  if (!Array.isArray(body)) throw new Error('not a list');
  const asked = new Set(ids);
  const rows = new Map();
  for (const row of body) {
    if (row === null || typeof row !== 'object' || !asked.has(row.id) || rows.has(row.id)) {
      throw new Error('a row of a coin not asked for');
    }
    const kept = {};
    for (const field of FIELDS) if (field in row) kept[field] = row[field];
    rows.set(row.id, kept);
  }
  return rows;
}

/**
 * Rows kept in [memory] (a Map) and in [edge] (the Cache API), each until TTL_SECONDS after CoinGecko was asked
 * ([now] gives the time in ms). get(id) gives { row } (row null: CoinGecko does not know the coin) or undefined;
 * put(id, row) keeps a row CoinGecko just gave.
 */
export function keptRows(memory, edge, now) {
  function remember(id, kept) {
    if (memory.size >= MEMORY_ROWS) {
      for (const [key, value] of memory) if (value.at + TTL_MS <= now()) memory.delete(key);
      if (memory.size >= MEMORY_ROWS) memory.clear();
    }
    memory.set(id, kept);
  }
  return {
    async get(id) {
      const mine = memory.get(id);
      if (mine && mine.at + TTL_MS > now()) return mine;
      const found = await edge.match(cacheKey(id));
      if (!found) return undefined;
      const kept = await found.json();
      if (!kept || typeof kept.at !== 'number' || kept.at + TTL_MS <= now()) return undefined;
      remember(id, kept);
      return kept;
    },
    put(id, row) {
      const kept = { row, at: now() };
      remember(id, kept);
      return edge.put(cacheKey(id), new Response(JSON.stringify(kept), {
        headers: { 'content-type': 'application/json', 'cache-control': `max-age=${TTL_SECONDS}` },
      }));
    },
  };
}

function cacheKey(id) {
  return new Request(CACHE_ROOT + encodeURIComponent(id));
}

function json(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

function error(status, what) {
  return json(status, { error: what });
}
