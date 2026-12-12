// Checks firestore.rules on the local Firestore emulator: run `npm test` in firebase/.
// Each record is written the way the app writes it (a whole document with updatedAt = server time),
// then one field at a time is broken to show the rules refuse it.
import { after, afterEach, before, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { Timestamp, deleteDoc, doc, getDoc, serverTimestamp, setDoc, updateDoc } from 'firebase/firestore';

const OWNER = 'alice';
const STRANGER = 'mallory';
const BOOKS = [
  ['the main portfolio', `users/${OWNER}`],
  ['an extra portfolio', `users/${OWNER}/portfolios/book1`],
];

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-coinfolio',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
afterEach(() => env.clearFirestore());
after(() => env.cleanup());

const owner = () => env.authenticatedContext(OWNER).firestore();
const stranger = () => env.authenticatedContext(STRANGER).firestore();
const nobody = () => env.unauthenticatedContext().firestore();

function write(db, path, data) {
  return setDoc(doc(db, path), { ...data, updatedAt: serverTimestamp() });
}

function without(data, field) {
  const copy = { ...data };
  delete copy[field];
  return copy;
}

// Each case: a name and the record with one thing wrong.
async function refusesEach(path, cases) {
  for (const [name, data] of cases) {
    await assertFails(write(owner(), path, data)).catch((error) => {
      throw new Error(`${path}: ${name} was accepted`, { cause: error });
    });
  }
}

function ownerOnly(path, data) {
  test('only the signed-in owner reads, writes and deletes it', async () => {
    await assertSucceeds(write(owner(), path, data));
    await assertSucceeds(getDoc(doc(owner(), path)));
    await assertFails(getDoc(doc(stranger(), path)));
    await assertFails(getDoc(doc(nobody(), path)));
    await assertFails(write(stranger(), path, data));
    await assertFails(write(nobody(), path, data));
    await assertFails(deleteDoc(doc(stranger(), path)));
    await assertSucceeds(deleteDoc(doc(owner(), path)));
  });
  test('updatedAt must be the server time of this write', async () => {
    await assertFails(setDoc(doc(owner(), path), { ...data, updatedAt: Timestamp.fromMillis(1_700_000_000_000) }));
    await assertFails(setDoc(doc(owner(), path), data));
    await assertSucceeds(write(owner(), path, data));
    await assertFails(updateDoc(doc(owner(), path), { [Object.keys(data)[0]]: Object.values(data)[0] }));
  });
}

const PURCHASE = { coin: 'bitcoin', quantity: 0.5, price: 60000, date: '2024-03-01', invested: 30000 };
// The same purchase paid in euros: 55 000 EUR for one coin, 27 500 EUR in all, 1 EUR = 1.08 USD that day.
const IN_EUR = {
  coin: 'bitcoin', quantity: 0.5, date: '2024-03-01',
  currency: 'EUR', dealPrice: 55000, dealAmount: 27500, usdRate: 1.08,
};

for (const [book, base] of BOOKS) {
  describe(`purchases in ${book}`, () => {
    const path = `${base}/purchases/p1`;
    ownerOnly(path, PURCHASE);

    test('a purchase in USD with every field is accepted', async () => {
      await assertSucceeds(write(owner(), path, PURCHASE));
      await assertSucceeds(write(owner(), `${base}/purchases/A-z_09`, { ...PURCHASE, price: 0, invested: 0 }));
      await assertSucceeds(write(owner(), path, { ...PURCHASE, coin: 'usd-coin.e', quantity: 1e15 }));
      await assertSucceeds(write(owner(), path, { ...PURCHASE, price: 1e15, invested: 1e30 }));
    });

    test('a missing, extra or malformed field is refused', async () => {
      await refusesEach(path, [
        ...Object.keys(PURCHASE).map((field) => [`no ${field}`, without(PURCHASE, field)]),
        ['an extra note', { ...PURCHASE, note: 'x' }],
        ['a currency field', { ...PURCHASE, currency: 'EUR' }],
        ['quantity 0', { ...PURCHASE, quantity: 0 }],
        ['a negative quantity', { ...PURCHASE, quantity: -1 }],
        ['quantity over 1e15', { ...PURCHASE, quantity: 2e15 }],
        ['quantity as text', { ...PURCHASE, quantity: '0.5' }],
        ['a negative price', { ...PURCHASE, price: -1 }],
        ['price over 1e15', { ...PURCHASE, price: 2e15 }],
        ['price as text', { ...PURCHASE, price: '60000' }],
        ['a negative investment', { ...PURCHASE, invested: -1 }],
        ['investment over 1e30', { ...PURCHASE, invested: 2e30 }],
        ['a date without leading zeros', { ...PURCHASE, date: '2024-3-1' }],
        ['a date with time', { ...PURCHASE, date: '2024-03-01T10:00' }],
        ['a coin id in capitals', { ...PURCHASE, coin: 'Bitcoin' }],
        ['a coin id starting with a dot', { ...PURCHASE, coin: '.bitcoin' }],
      ]);
      await assertFails(write(owner(), `${base}/purchases/p.1`, PURCHASE));
    });

    test('a purchase in another currency with its USD rate is accepted', async () => {
      await assertSucceeds(write(owner(), path, IN_EUR));
      await assertSucceeds(write(owner(), `${base}/purchases/p2`, { ...IN_EUR, currency: 'ILS', usdRate: 0.27 }));
      await assertSucceeds(write(owner(), path, { ...IN_EUR, currency: 'IRR', usdRate: 0.0000238 }));
      await assertSucceeds(write(owner(), path, { ...IN_EUR, dealPrice: 0, dealAmount: 0 }));
      await assertSucceeds(write(owner(), path, { ...IN_EUR, dealPrice: 1e15, dealAmount: 1e30, usdRate: 1e6 }));
      // A purchase written in USD can be changed to another currency and back.
      await assertSucceeds(write(owner(), path, PURCHASE));
      await assertSucceeds(write(owner(), path, IN_EUR));
      await assertSucceeds(write(owner(), path, PURCHASE));
    });

    test('a purchase in another currency with a missing, extra or malformed field is refused', async () => {
      await refusesEach(path, [
        ...Object.keys(IN_EUR).map((field) => [`no ${field}`, without(IN_EUR, field)]),
        ['a price in USD as well', { ...IN_EUR, price: 64800 }],
        ['an amount in USD as well', { ...IN_EUR, invested: 32400 }],
        ['both USD fields as well', { ...IN_EUR, price: 64800, invested: 32400 }],
        ['a note', { ...IN_EUR, note: 'x' }],
        ['USD named as the other currency', { ...IN_EUR, currency: 'USD' }],
        ['a currency in small letters', { ...IN_EUR, currency: 'eur' }],
        ['a currency of four letters', { ...IN_EUR, currency: 'EURO' }],
        ['a currency of two letters', { ...IN_EUR, currency: 'EU' }],
        ['a currency as a number', { ...IN_EUR, currency: 978 }],
        ['a negative deal price', { ...IN_EUR, dealPrice: -1 }],
        ['a deal price over 1e15', { ...IN_EUR, dealPrice: 2e15 }],
        ['a deal price as text', { ...IN_EUR, dealPrice: '55000' }],
        ['a negative deal amount', { ...IN_EUR, dealAmount: -1 }],
        ['a deal amount over 1e30', { ...IN_EUR, dealAmount: 2e30 }],
        ['a rate of 0', { ...IN_EUR, usdRate: 0 }],
        ['a negative rate', { ...IN_EUR, usdRate: -1.08 }],
        ['a rate over 1e6', { ...IN_EUR, usdRate: 2e6 }],
        ['a rate as text', { ...IN_EUR, usdRate: '1.08' }],
        ['quantity 0', { ...IN_EUR, quantity: 0 }],
        ['a coin id in capitals', { ...IN_EUR, coin: 'Bitcoin' }],
        ['a date without leading zeros', { ...IN_EUR, date: '2024-3-1' }],
      ]);
    });
  });

  describe(`assets in ${book}`, () => {
    const ASSET = { name: 'Bitcoin', symbol: 'BTC' };
    const path = `${base}/assets/bitcoin`;
    ownerOnly(path, ASSET);

    test('a coin name and symbol under the coin id are accepted', async () => {
      await assertSucceeds(write(owner(), path, ASSET));
      await assertSucceeds(write(owner(), path, { name: 'n'.repeat(100), symbol: 's'.repeat(24) }));
    });

    test('a wrong id or field is refused', async () => {
      await refusesEach(path, [
        ['no name', without(ASSET, 'name')],
        ['no symbol', without(ASSET, 'symbol')],
        ['an extra field', { ...ASSET, rank: 1 }],
        ['an empty name', { ...ASSET, name: '' }],
        ['a name over 100 letters', { ...ASSET, name: 'n'.repeat(101) }],
        ['an empty symbol', { ...ASSET, symbol: '' }],
        ['a symbol over 24 letters', { ...ASSET, symbol: 's'.repeat(25) }],
      ]);
      await assertFails(write(owner(), `${base}/assets/Bitcoin`, ASSET));
    });
  });

  describe(`other assets in ${book}`, () => {
    const OTHER = { name: 'Deposit', value: 1000, currency: 'EUR' };
    const path = `${base}/otherAssets/o1`;
    ownerOnly(path, OTHER);

    test('USD, EUR and RUB amounts are accepted', async () => {
      for (const currency of ['USD', 'EUR', 'RUB']) {
        await assertSucceeds(write(owner(), path, { ...OTHER, currency }));
      }
      await assertSucceeds(write(owner(), path, { ...OTHER, value: 1e30 }));
    });

    test('another currency or a wrong field is refused', async () => {
      await refusesEach(path, [
        ...Object.keys(OTHER).map((field) => [`no ${field}`, without(OTHER, field)]),
        ['ILS', { ...OTHER, currency: 'ILS' }],
        ['a currency in small letters', { ...OTHER, currency: 'eur' }],
        ['a negative value', { ...OTHER, value: -1 }],
        ['a value over 1e30', { ...OTHER, value: 2e30 }],
        ['an empty name', { ...OTHER, name: '' }],
        ['a name over 100 letters', { ...OTHER, name: 'n'.repeat(101) }],
        ['an extra field', { ...OTHER, note: 'x' }],
      ]);
    });
  });

  describe(`balance operations in ${book}`, () => {
    const FEE = { coin: 'bitcoin', type: 'fee', quantity: -0.001, date: '2024-03-02', note: '' };
    const SALE = { ...FEE, type: 'sale', quantity: -0.1, price: 65000, proceeds: 6500 };
    const path = `${base}/balanceOperations/op1`;
    ownerOnly(path, FEE);

    test('fees, adjustments, sales and income are accepted', async () => {
      await assertSucceeds(write(owner(), path, FEE));
      await assertSucceeds(write(owner(), path, { ...FEE, type: 'adjustment', quantity: 0.2 }));
      await assertSucceeds(write(owner(), path, { ...FEE, type: 'adjustment', quantity: -0.2, note: 'n'.repeat(500) }));
      await assertSucceeds(write(owner(), path, SALE));
      await assertSucceeds(write(owner(), path, { ...SALE, type: 'income', quantity: 0.01, price: 0, proceeds: 0 }));
    });

    test('a wrong sign, type or field is refused', async () => {
      await refusesEach(path, [
        ...Object.keys(FEE).map((field) => [`no ${field}`, without(FEE, field)]),
        ['a fee that adds coins', { ...FEE, quantity: 0.001 }],
        ['quantity 0', { ...FEE, type: 'adjustment', quantity: 0 }],
        ['quantity over 1e15', { ...FEE, quantity: -2e15 }],
        ['an unknown type', { ...FEE, type: 'gift' }],
        ['a note over 500 letters', { ...FEE, note: 'n'.repeat(501) }],
        ['a fee with a price', { ...FEE, price: 1, proceeds: 1 }],
        ['a sale that adds coins', { ...SALE, quantity: 0.1 }],
        ['income that takes coins', { ...SALE, type: 'income' }],
        ['a sale without proceeds', without(SALE, 'proceeds')],
        ['a sale without price', without(SALE, 'price')],
        ['a negative sale price', { ...SALE, price: -1 }],
        ['proceeds over 1e30', { ...SALE, proceeds: 2e30 }],
        ['a bad date', { ...SALE, date: '02.03.2024' }],
      ]);
    });
  });
}

describe('extra portfolios', () => {
  const BOOK = { name: 'Long term' };
  const path = `users/${OWNER}/portfolios/book1`;
  ownerOnly(path, BOOK);

  test('a name and an optional archived flag are accepted', async () => {
    await assertSucceeds(write(owner(), path, BOOK));
    await assertSucceeds(write(owner(), path, { ...BOOK, archived: true }));
    await assertSucceeds(write(owner(), path, { name: 'n'.repeat(60), archived: false }));
  });

  test('renaming and archiving merge into the portfolio, as CloudBooks writes them', async () => {
    const merge = (data) => setDoc(doc(owner(), path), { ...data, updatedAt: serverTimestamp() }, { merge: true });
    await assertFails(merge({ archived: true }));
    await assertSucceeds(merge(BOOK));
    await assertSucceeds(merge({ archived: true }));
    await assertSucceeds(merge({ name: 'Renamed' }));
    await assertFails(merge({ archived: 'yes' }));
  });

  test('a wrong id or field is refused', async () => {
    await refusesEach(path, [
      ['no name', {}],
      ['an empty name', { name: '' }],
      ['a name over 60 letters', { name: 'n'.repeat(61) }],
      ['archived as text', { ...BOOK, archived: 'yes' }],
      ['an extra field', { ...BOOK, color: 'red' }],
    ]);
    await assertFails(write(owner(), `users/${OWNER}/portfolios/book.1`, BOOK));
    await assertFails(write(owner(), `users/${OWNER}/portfolios/book.1/purchases/p1`, PURCHASE));
  });
});

test('nothing outside users/{uid} can be read or written', async () => {
  await assertFails(getDoc(doc(owner(), 'prices/bitcoin')));
  await assertFails(write(owner(), 'prices/bitcoin', { usd: 1 }));
  await assertFails(write(owner(), `users/${OWNER}`, { name: 'Alice' }));
  await assertFails(write(owner(), `users/${OWNER}/settings/main`, { currency: 'EUR' }));
});
