// The price proxy without Cloudflare: CoinGecko, the Cache API, App Check and the clock are fakes. Run: node --test
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { BAD, HEADER, OK, UNAVAILABLE } from '../src/appcheck.mjs';
import { MAX_IDS, MEMORY_ROWS, TTL_SECONDS, coinIds, handle, keptRows, rowsOf } from '../src/worker.mjs';

const PROJECT = '123456789012';
const GOOD_TOKEN = 'a-good-token';

const BITCOIN = {
  id: 'bitcoin', symbol: 'btc', name: 'Bitcoin', current_price: 64000.5, market_cap_rank: 1,
  price_change_percentage_24h: -1.25, last_updated: '2026-12-12T10:00:00.000Z',
  image: 'https://coin-images.coingecko.com/coins/images/1/large/bitcoin.png', circulating_supply: 19990000,
  total_volume: 123,
};
const ETHEREUM = {
  id: 'ethereum', current_price: 3100, market_cap_rank: 2, price_change_percentage_24h: 2.5,
  last_updated: '2026-12-12T10:00:01.000Z', image: 'https://coin-images.coingecko.com/coins/images/279/large/e.png',
};
const APP_FIELDS = [
  'id', 'current_price', 'market_cap_rank', 'price_change_percentage_24h', 'last_updated', 'image', 'circulating_supply',
];

/** What the app gets of a CoinGecko row: its fields only. */
function seen(row) {
  return Object.fromEntries(APP_FIELDS.filter((field) => field in row).map((field) => [field, row[field]]));
}

/** The Cache API of one Cloudflare location: keeps a response for its max-age by the fake clock. */
class Edge {
  constructor(clock) { this.clock = clock; this.kept = new Map(); }
  async match(request) {
    const found = this.kept.get(request.url);
    if (!found || found.until <= this.clock.now) return undefined;
    return new Response(found.body, { headers: found.headers });
  }
  async put(request, response) {
    const age = Number(/max-age=(\d+)/.exec(response.headers.get('cache-control'))[1]);
    this.kept.set(request.url, {
      body: await response.text(), headers: response.headers, until: this.clock.now + age * 1000,
    });
  }
}

/**
 * A proxy instance with its own memory, CoinGecko answering [answer] (a function of the URL asked). Its App Check
 * finds GOOD_TOKEN good and any other token bad, unless [verdict] says otherwise; [env] adds to a Worker set up for
 * PROJECT.
 */
function proxy({ answer, clock = { now: 1_000_000 }, edge = new Edge(clock), env = {}, verdict } = {}) {
  const asked = [];
  const kept = [];
  const checked = [];
  const tools = {
    fetch: async (url, init) => {
      asked.push({ url: new URL(url), headers: init.headers });
      return answer(new URL(url));
    },
    rows: keptRows(new Map(), edge, () => clock.now),
    keep: (promise) => kept.push(promise),
    appCheck: {
      check: async (token, project) => {
        checked.push({ token, project });
        return verdict ?? (token === GOOD_TOKEN ? OK : BAD);
      },
    },
  };
  const worker = { FIREBASE_PROJECT_NUMBER: PROJECT, ...env };
  return {
    asked, checked, clock, edge,
    async get(path, method = 'GET', headers = { [HEADER]: GOOD_TOKEN }) {
      const request = new Request(`https://proxy.example${path}`, { method, headers });
      const response = await handle(request, worker, tools);
      await Promise.all(kept.splice(0));
      return { status: response.status, body: await response.json(), headers: response.headers };
    },
  };
}

/** CoinGecko knowing [rows]: it answers the ones asked, in its own order (by market cap), like /coins/markets. */
function coingecko(...rows) {
  return (url) => {
    const ids = url.searchParams.get('ids').split(',');
    return Response.json(rows.filter((row) => ids.includes(row.id)));
  };
}

test('the rows of the coins asked, in the order asked, with only the fields the app reads', async () => {
  const p = proxy({ answer: coingecko(BITCOIN, ETHEREUM) });
  const answer = await p.get('/v1/markets?ids=ethereum,bitcoin');
  assert.equal(answer.status, 200);
  assert.deepEqual(answer.body, [seen(ETHEREUM), seen(BITCOIN)]);
  assert.equal(answer.headers.get('cache-control'), 'no-store');
  assert.equal(p.asked.length, 1, 'one request to CoinGecko for all the coins');
  const url = p.asked[0].url;
  assert.equal(url.origin + url.pathname, 'https://api.coingecko.com/api/v3/coins/markets');
  assert.equal(url.searchParams.get('vs_currency'), 'usd');
  assert.equal(url.searchParams.get('ids'), 'ethereum,bitcoin');
  assert.equal(url.searchParams.get('per_page'), '250');
});

test('a coin CoinGecko does not know is left out, never given a price', async () => {
  const p = proxy({ answer: coingecko(BITCOIN) });
  const answer = await p.get('/v1/markets?ids=bitcoin,no-such-coin');
  assert.deepEqual(answer.body, [seen(BITCOIN)]);
});

test('within a minute the kept rows answer and CoinGecko is not asked again', async () => {
  const p = proxy({ answer: coingecko(BITCOIN, ETHEREUM) });
  await p.get('/v1/markets?ids=bitcoin,no-such-coin');
  p.clock.now += TTL_SECONDS * 1000 - 1;
  const again = await p.get('/v1/markets?ids=bitcoin,no-such-coin');
  assert.deepEqual(again.body, [seen(BITCOIN)]);
  assert.equal(p.asked.length, 1, 'a coin CoinGecko does not know is kept too');
});

test('after a minute CoinGecko is asked again', async () => {
  let price = 64000;
  const p = proxy({ answer: () => Response.json([{ ...BITCOIN, current_price: price }]) });
  await p.get('/v1/markets?ids=bitcoin');
  price = 65000;
  p.clock.now += TTL_SECONDS * 1000;
  const later = await p.get('/v1/markets?ids=bitcoin');
  assert.equal(p.asked.length, 2);
  assert.equal(later.body[0].current_price, 65000);
});

test('only the coins without a kept row are asked, and the answer keeps the order asked', async () => {
  const p = proxy({ answer: coingecko(BITCOIN, ETHEREUM) });
  await p.get('/v1/markets?ids=bitcoin');
  const answer = await p.get('/v1/markets?ids=ethereum,bitcoin');
  assert.deepEqual(answer.body, [seen(ETHEREUM), seen(BITCOIN)]);
  assert.equal(p.asked[1].url.searchParams.get('ids'), 'ethereum');
});

test('a row kept by another instance of the same location is used, and only for the rest of its minute', async () => {
  const clock = { now: 1_000_000 };
  const edge = new Edge(clock);
  const first = proxy({ answer: coingecko(BITCOIN), clock, edge });
  await first.get('/v1/markets?ids=bitcoin');
  clock.now += 30_000;
  const second = proxy({ answer: coingecko(BITCOIN), clock, edge });
  assert.deepEqual((await second.get('/v1/markets?ids=bitcoin')).body, [seen(BITCOIN)]);
  assert.equal(second.asked.length, 0);
  clock.now += 30_000;
  await second.get('/v1/markets?ids=bitcoin');
  assert.equal(second.asked.length, 1, 'the second instance keeps the row only until a minute after CoinGecko');
});

test('a row the location kept past its minute is not used', async () => {
  const clock = { now: 1_000_000 };
  const lazy = new Edge(clock);
  lazy.match = async () => new Response(JSON.stringify({ row: BITCOIN, at: clock.now - TTL_SECONDS * 1000 }));
  const p = proxy({ answer: coingecko(BITCOIN), clock, edge: lazy });
  await p.get('/v1/markets?ids=bitcoin');
  assert.equal(p.asked.length, 1);
});

test('when CoinGecko fails the answer is an error, not a partial list, and nothing is kept', async () => {
  let up = false;
  const p = proxy({ answer: () => (up ? Response.json([BITCOIN]) : new Response('slow down', { status: 429 })) });
  const failed = await p.get('/v1/markets?ids=bitcoin');
  assert.equal(failed.status, 502);
  assert.deepEqual(failed.body, { error: 'upstream' });
  up = true;
  const next = await p.get('/v1/markets?ids=bitcoin');
  assert.deepEqual(next.body, [seen(BITCOIN)]);
  assert.equal(p.asked.length, 2);
});

test('an answer of CoinGecko that is not a list of the coins asked is an error', async () => {
  const answers = [
    () => Response.json({ status: { error_code: 429 } }),
    () => new Response(JSON.stringify([BITCOIN]), { status: 503 }),
    () => Response.json(''),
    () => Response.json([ETHEREUM]),
    () => Response.json([BITCOIN, BITCOIN]),
    () => Response.json([null]),
    () => new Response('<html>', { status: 200 }),
  ];
  for (const answer of answers) {
    const p = proxy({ answer });
    assert.equal((await p.get('/v1/markets?ids=bitcoin')).status, 502, String(answer));
  }
});

test('a CoinGecko key is sent when the Worker has one, and only then', async () => {
  const with_ = proxy({ answer: coingecko(BITCOIN), env: { COINGECKO_API_KEY: 'demo-key' } });
  await with_.get('/v1/markets?ids=bitcoin');
  assert.equal(with_.asked[0].headers['x-cg-demo-api-key'], 'demo-key');
  const without = proxy({ answer: coingecko(BITCOIN) });
  await without.get('/v1/markets?ids=bitcoin');
  assert.equal('x-cg-demo-api-key' in without.asked[0].headers, false);
});

test('a request that is not a list of coin ids is refused without asking CoinGecko', async () => {
  const p = proxy({ answer: coingecko(BITCOIN) });
  const many = Array.from({ length: MAX_IDS + 1 }, (_, i) => `coin-${i}`).join(',');
  const refused = [
    ['/v1/markets', 400], ['/v1/markets?ids=', 400], ['/v1/markets?ids=Bitcoin', 400],
    ['/v1/markets?ids=bitcoin,,ethereum', 400], ['/v1/markets?ids=bit%20coin', 400],
    ['/v1/markets?ids=-bitcoin', 400], [`/v1/markets?ids=${'a'.repeat(129)}`, 400], [`/v1/markets?ids=${many}`, 400],
    ['/v1/prices?ids=bitcoin', 404], ['/', 404],
  ];
  for (const [path, status] of refused) assert.equal((await p.get(path)).status, status, path);
  assert.equal((await p.get('/v1/markets?ids=bitcoin', 'POST')).status, 405);
  assert.equal(p.asked.length, 0);
});

test('the token the app sent and the project are what App Check is asked about', async () => {
  const p = proxy({ answer: coingecko(BITCOIN) });
  assert.equal((await p.get('/v1/markets?ids=bitcoin')).status, 200);
  assert.deepEqual(p.checked, [{ token: GOOD_TOKEN, project: PROJECT }]);
});

test('without a good App Check token nothing is answered and CoinGecko is not asked', async () => {
  const p = proxy({ answer: coingecko(BITCOIN) });
  for (const headers of [{}, { [HEADER]: 'a-forged-token' }]) {
    const answer = await p.get('/v1/markets?ids=bitcoin', 'GET', headers);
    assert.equal(answer.status, 401);
    assert.deepEqual(answer.body, { error: 'app-check' });
  }
  assert.equal(p.checked[0].token, null, 'no header: App Check is asked about no token');
  assert.equal((await p.get('/v1/markets?ids=Bitcoin', 'GET', {})).status, 401, 'refused before the ids are read');
  assert.equal(p.asked.length, 0);
});

test('when App Check cannot check the token, nothing is answered (503) and CoinGecko is not asked', async () => {
  const p = proxy({ answer: coingecko(BITCOIN), verdict: UNAVAILABLE });
  const answer = await p.get('/v1/markets?ids=bitcoin');
  assert.equal(answer.status, 503);
  assert.deepEqual(answer.body, { error: 'app-check-keys' });
  assert.equal(p.asked.length, 0);
});

test('a Worker without its Firebase project answers nothing, whatever the token', async () => {
  for (const project of [undefined, '', 'coinfolio-app']) {
    const p = proxy({ answer: coingecko(BITCOIN), env: { FIREBASE_PROJECT_NUMBER: project } });
    const answer = await p.get('/v1/markets?ids=bitcoin');
    assert.equal(answer.status, 503, String(project));
    assert.deepEqual(answer.body, { error: 'app-check-unset' });
    assert.equal(p.checked.length, 0);
    assert.equal(p.asked.length, 0);
  }
});

test('coin ids: each once, in order; the most is one page of CoinGecko', () => {
  assert.deepEqual(coinIds('bitcoin,ethereum,bitcoin'), ['bitcoin', 'ethereum']);
  assert.deepEqual(coinIds('usd-coin,wrapped-steth,a.b_c'), ['usd-coin', 'wrapped-steth', 'a.b_c']);
  const most = Array.from({ length: MAX_IDS }, (_, i) => `coin-${i}`);
  assert.deepEqual(coinIds(most.join(',')), most);
  assert.equal(coinIds(null), null);
});

test('rows of CoinGecko keep only the fields the app reads', () => {
  const rows = rowsOf([BITCOIN], ['bitcoin', 'ethereum']);
  assert.deepEqual([...rows.keys()], ['bitcoin']);
  assert.deepEqual(Object.keys(rows.get('bitcoin')), APP_FIELDS);
  assert.throws(() => rowsOf({}, ['bitcoin']));
  assert.throws(() => rowsOf('', ['bitcoin']), 'an empty answer is not "no coin known"');
});

test('an instance keeps at most MEMORY_ROWS rows in memory, dropping the expired ones first', async () => {
  const clock = { now: 0 };
  const memory = new Map();
  const nowhere = { match: async () => undefined, put: async () => {} };
  const rows = keptRows(memory, nowhere, () => clock.now);
  await rows.put('old', null);
  clock.now = TTL_SECONDS * 1000;
  for (let i = 1; i < MEMORY_ROWS; i++) await rows.put(`coin-${i}`, null);
  assert.equal(memory.size, MEMORY_ROWS);
  await rows.put('one-more', null);
  assert.equal(memory.has('old'), false, 'the expired row went first');
  assert.equal(memory.size, MEMORY_ROWS);
  await rows.put('and-another', null);
  assert.equal(memory.size, 1, 'with none expired, memory starts again');
});
