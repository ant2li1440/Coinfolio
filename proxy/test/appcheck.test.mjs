// App Check in the price proxy without Firebase: tokens are signed with keys made here, and Firebase's key list and
// the clock are fakes. Run: node --test
import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  BAD, HEADER, JWKS_URL, KEYS_MS, MAX_TOKEN, OK, RETRY_MS, UNAVAILABLE, appCheck, projectNumberOf,
} from '../src/appcheck.mjs';
import { handle, keptRows } from '../src/worker.mjs';

const PROJECT = '123456789012';
const RSA = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };

/** An RS256 key pair under key id [kid], with its public half as Firebase publishes it. */
async function keyPair(kid) {
  const pair = await crypto.subtle.generateKey(
    { ...RSA, modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]) }, true, ['sign', 'verify'],
  );
  const { n, e } = await crypto.subtle.exportKey('jwk', pair.publicKey);
  return { kid, privateKey: pair.privateKey, jwk: { kty: 'RSA', use: 'sig', alg: 'RS256', kid, n, e } };
}

const FIREBASE = await keyPair('key-1');
const NEXT = await keyPair('key-2');
const STRANGER = await keyPair('key-1');

function part(value) {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

/**
 * An App Check token as Firebase gives one to the app at [clock]'s time, signed with [key]; [header] and [claims]
 * change it (a field set to undefined is left out).
 */
async function token(key, clock, { header = {}, claims = {} } = {}) {
  const seconds = Math.floor(clock.now / 1000);
  const head = part({ alg: 'RS256', typ: 'JWT', kid: key.kid, ...header });
  const body = part({
    sub: `1:${PROJECT}:android:0a1b2c3d4e5f6a7b`, aud: [`projects/${PROJECT}`, 'projects/coinfolio-app'],
    provider: 'play_integrity', iss: `https://firebaseappcheck.googleapis.com/${PROJECT}`,
    exp: seconds + 3600, iat: seconds, jti: 'jti-1', ...claims,
  });
  const signature = await crypto.subtle.sign(RSA, key.privateKey, new TextEncoder().encode(`${head}.${body}`));
  return `${head}.${body}.${Buffer.from(signature).toString('base64url')}`;
}

/** Firebase publishing [keys]; asked counts the requests for them, failing makes it answer 503. */
function firebase(...keys) {
  const state = { keys, asked: 0, failing: false, body: null };
  state.fetch = async (url) => {
    assert.equal(url, JWKS_URL);
    state.asked += 1;
    if (state.failing) return Response.json({ error: 'unavailable' }, { status: 503 });
    return Response.json(state.body ?? { keys: state.keys.map((key) => key.jwk) });
  };
  return state;
}

function setUp(...keys) {
  const clock = { now: 1_800_000_000_000 };
  const keysOf = firebase(...keys);
  return { clock, firebase: keysOf, checker: appCheck(keysOf.fetch, () => clock.now) };
}

test('a token Firebase signed for the project, naming the app and not expired, is good', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  assert.equal(f.asked, 1);
});

test('Firebase\'s keys are kept for six hours, then asked for again', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const start = clock.now;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  clock.now = start + KEYS_MS - 1;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  assert.equal(f.asked, 1);
  clock.now = start + KEYS_MS;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  assert.equal(f.asked, 2);
});

test('no token, or not a JWT, is bad, and no keys are asked for', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const good = await token(FIREBASE, clock);
  const [head, body, signature] = good.split('.');
  const notJson = Buffer.from('{"alg":').toString('base64url');
  const tooLong = `${good}${'A'.repeat(MAX_TOKEN - good.length + 1)}`;
  const tokens = [
    null, '', 'abc', `${head}.${body}`, `${good}.${signature}`, `${head}.${body}.a+b`, `${head}.${body}.`,
    `${notJson}.${body}.${signature}`, `${head}.${notJson}.${signature}`, `${part([1])}.${body}.${signature}`,
    `${head}.${part('text')}.${signature}`, tooLong,
  ];
  for (const each of tokens) assert.equal(await checker.check(each, PROJECT), BAD, String(each).slice(0, 40));
  assert.equal(f.asked, 0);
});

test('only an RS256 JWT with a key id is checked', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const headers = [{ alg: 'HS256' }, { alg: 'none' }, { alg: 'RS512' }, { typ: 'JOSE' }, { kid: undefined }, { kid: 1 }];
  for (const header of headers) {
    assert.equal(await checker.check(await token(FIREBASE, clock, { header }), PROJECT), BAD, JSON.stringify(header));
  }
  assert.equal(f.asked, 0);
});

test('a token of another project, of no app or expired is bad, and no keys are asked for', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const seconds = clock.now / 1000;
  const claims = [
    { iss: 'https://firebaseappcheck.googleapis.com/999999999999' }, { iss: `https://evil.example/${PROJECT}` },
    { iss: undefined }, { aud: ['projects/999999999999'] }, { aud: `projects/${PROJECT}` }, { aud: undefined },
    { exp: seconds }, { exp: seconds - 60 }, { exp: String(seconds + 60) }, { exp: undefined },
    { sub: '' }, { sub: undefined },
  ];
  for (const each of claims) {
    assert.equal(await checker.check(await token(FIREBASE, clock, { claims: each }), PROJECT), BAD, JSON.stringify(each));
  }
  assert.equal(f.asked, 0);
  assert.equal(await checker.check(await token(FIREBASE, clock, { claims: { exp: seconds + 1 } }), PROJECT), OK);
  assert.equal(await checker.check(await token(FIREBASE, clock), '999999999999'), BAD, 'another project\'s Worker');
});

test('a token signed with another key, or changed after signing, is bad', async () => {
  const { clock, checker } = setUp(FIREBASE);
  assert.equal(await checker.check(await token(STRANGER, clock), PROJECT), BAD);
  const [head, , signature] = (await token(FIREBASE, clock)).split('.');
  const [, otherBody] = (await token(FIREBASE, clock, { claims: { sub: `1:${PROJECT}:android:ffff` } })).split('.');
  assert.equal(await checker.check(`${head}.${otherBody}.${signature}`, PROJECT), BAD);
  assert.equal(await checker.check(`${head}.${otherBody}.${signature.slice(0, -4)}`, PROJECT), BAD, 'short signature');
});

test('a key id not among the keys kept makes it ask Firebase again, at most once a minute', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const start = clock.now;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  f.keys = [FIREBASE, NEXT];
  clock.now = start + RETRY_MS - 1;
  assert.equal(await checker.check(await token(NEXT, clock), PROJECT), BAD, 'asked less than a minute ago');
  assert.equal(await checker.check(await token(FIREBASE, clock, { header: { kid: 'no-such-key' } }), PROJECT), BAD);
  assert.equal(f.asked, 1);
  clock.now = start + RETRY_MS;
  assert.equal(await checker.check(await token(NEXT, clock), PROJECT), OK, 'the key Firebase turned to');
  assert.equal(f.asked, 2);
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  assert.equal(await checker.check(await token(FIREBASE, clock, { header: { kid: 'no-such-key' } }), PROJECT), BAD);
  assert.equal(f.asked, 2);
});

test('when Firebase\'s keys cannot be had, tokens cannot be checked, and Firebase is asked at most once a minute',
  async () => {
    const { clock, firebase: f, checker } = setUp(FIREBASE);
    const start = clock.now;
    f.failing = true;
    assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), UNAVAILABLE);
    clock.now = start + RETRY_MS - 1;
    assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), UNAVAILABLE);
    assert.equal(f.asked, 1);
    f.failing = false;
    clock.now = start + RETRY_MS;
    assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
    assert.equal(f.asked, 2);
  });

test('the keys kept stay good while Firebase fails, until their six hours are over', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const start = clock.now;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  f.failing = true;
  clock.now = start + 60 * 60 * 1000;
  assert.equal(await checker.check(await token(NEXT, clock), PROJECT), BAD, 'an unknown key, Firebase failing');
  assert.equal(f.asked, 2);
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), OK);
  clock.now = start + KEYS_MS;
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), UNAVAILABLE);
  assert.equal(f.asked, 3);
});

test('Firebase answering something that is not a key list counts as failing', async () => {
  for (const body of [{}, { keys: 'none' }, { keys: [] }, [FIREBASE.jwk]]) {
    const { clock, firebase: f, checker } = setUp(FIREBASE);
    f.body = body;
    assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), UNAVAILABLE, JSON.stringify(body));
  }
});

test('only RS256 signing keys of the list are used', async () => {
  const { clock, firebase: f, checker } = setUp();
  const other = (key, change) => ({ ...key.jwk, ...change });
  f.body = {
    keys: [
      other(FIREBASE, { alg: 'RS512' }), other(STRANGER, { kid: 'enc', use: 'enc' }), other(NEXT, { kty: 'EC' }),
      null, other(NEXT, { kid: 'no-modulus', n: '' }), other(NEXT, { kid: 'not-base64', e: 'AQ+B' }),
      other(NEXT, { kid: 'number', n: 123 }),
    ],
  };
  assert.equal(await checker.check(await token(FIREBASE, clock), PROJECT), UNAVAILABLE, 'none of them is usable');
  clock.now += RETRY_MS;
  f.body.keys.push(other(NEXT, { kid: 'key-2' }), other(NEXT, { kid: 'plain', alg: undefined, use: undefined }));
  for (const kid of ['key-1', 'enc']) {
    assert.equal(await checker.check(await token(STRANGER, clock, { header: { kid } }), PROJECT), BAD, kid);
  }
  for (const kid of ['enc', 'no-modulus', 'not-base64', 'number']) {
    assert.equal(await checker.check(await token(NEXT, clock, { header: { kid } }), PROJECT), BAD, kid);
  }
  assert.equal(await checker.check(await token(NEXT, clock), PROJECT), OK);
  assert.equal(await checker.check(await token(NEXT, clock, { header: { kid: 'plain' } }), PROJECT), OK);
});

test('tokens checked at the same time ask Firebase for its keys once', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const tokens = await Promise.all([1, 2, 3, 4, 5].map(() => token(FIREBASE, clock)));
  const verdicts = await Promise.all(tokens.map((each) => checker.check(each, PROJECT)));
  assert.deepEqual(verdicts, [OK, OK, OK, OK, OK]);
  assert.equal(f.asked, 1);
});

test('the Firebase project number of the Worker', () => {
  assert.equal(projectNumberOf({ FIREBASE_PROJECT_NUMBER: PROJECT }), PROJECT);
  assert.equal(projectNumberOf({ FIREBASE_PROJECT_NUMBER: 123456789012 }), PROJECT);
  const wrong = [undefined, null, '', 'coinfolio-app', '12 34', '-1', '1'.repeat(21), 1.5, -1, {}];
  for (const value of wrong) assert.equal(projectNumberOf({ FIREBASE_PROJECT_NUMBER: value }), null, String(value));
  assert.equal(projectNumberOf(undefined), null);
});

test('the Worker answers the app\'s token with prices, and refuses a request without one', async () => {
  const { clock, firebase: f, checker } = setUp(FIREBASE);
  const asked = [];
  const tools = {
    fetch: async (url) => {
      asked.push(url);
      return Response.json([{ id: 'bitcoin', current_price: 64000 }]);
    },
    rows: keptRows(new Map(), { match: async () => undefined, put: async () => {} }, () => clock.now),
    keep: () => {},
    appCheck: checker,
  };
  const env = { FIREBASE_PROJECT_NUMBER: PROJECT };
  const url = 'https://proxy.example/v1/markets?ids=bitcoin';
  const good = await handle(new Request(url, { headers: { [HEADER]: await token(FIREBASE, clock) } }), env, tools);
  assert.equal(good.status, 200);
  assert.deepEqual(await good.json(), [{ id: 'bitcoin', current_price: 64000 }]);
  const forged = await handle(new Request(url, { headers: { [HEADER]: await token(STRANGER, clock) } }), env, tools);
  assert.equal(forged.status, 401);
  assert.equal((await handle(new Request(url), env, tools)).status, 401);
  assert.equal(asked.length, 1);
  assert.equal(f.asked, 1);
});
