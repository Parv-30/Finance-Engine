import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import {
  addCompany,
  addSip,
  addTransaction,
  companies,
  decide,
  deleteTransaction,
  Failed,
  heldRows,
  navSeries,
  portfolioHistory,
  portfolioSummary,
  post,
  Refused,
  searchSchemes,
  sips,
  storedNav,
  transactions,
  updateCompany,
  updateSip,
  updateTransaction,
} from '../src/api.ts';

let calls: { url: string; init: RequestInit }[] = [];
let reply = () => new Response('[]', { status: 200 });

beforeEach(() => {
  calls = [];
  reply = () => new Response('[]', { status: 200 });
  globalThis.document = { cookie: 'other=1; XSRF-TOKEN=abc%3D123' } as Document;
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), init: init ?? {} });
    return reply();
  };
});

const header = (name: string) => new Headers(calls[0].init.headers).get(name);

test('a POST sends the token from the CSRF cookie', async () => {
  await post('/api/v1/something', { kind: 'RELOAD' });

  assert.equal(calls[0].init.method, 'POST');
  assert.equal(header('X-XSRF-TOKEN'), 'abc=123');
  assert.equal(header('Content-Type'), 'application/json');
  assert.equal(calls[0].init.body, '{"kind":"RELOAD"}');
});

test('a search puts the text in the query, encoded, and sends no token', async () => {
  await searchSchemes('a&b #1');

  assert.equal(calls[0].url, '/api/v1/marketdata/schemes?q=a%26b%20%231&limit=20');
  assert.equal(header('X-XSRF-TOKEN'), null);
});

test('the price series names the fund in the query and asks for every date', async () => {
  await navSeries(119551);

  assert.equal(calls[0].url, '/api/v1/marketdata/navs?scheme=119551&from=1900-01-01&to=9999-12-31');
});

test('a refused request fails with its status', async () => {
  reply = () => new Response('{}', { status: 403 });

  await assert.rejects(post('/api/v1/something'), /403/);
});

test('an answer without a body is not read as JSON', async () => {
  reply = () => new Response(null, { status: 204 });

  assert.equal(await post('/api/v1/something'), undefined);
});

test('the held rows are asked for up to the limit of the server', async () => {
  await heldRows();

  assert.equal(calls[0].url, '/api/v1/marketdata/navs/held?limit=200');
});

test('a decision is a POST on the row', async () => {
  reply = () => new Response(null, { status: 204 });

  await decide(7, 'accept');
  await decide(8, 'reject');

  assert.deepEqual(
    calls.map((call) => [call.init.method, call.url]),
    [
      ['POST', '/api/v1/marketdata/navs/held/7/accept'],
      ['POST', '/api/v1/marketdata/navs/held/8/reject'],
    ],
  );
});

test('a refused decision carries the reason of the server', async () => {
  reply = () => new Response('{"status":409,"detail":"The row is already decided"}', { status: 409 });

  await assert.rejects(decide(7, 'reject'), (error) => error instanceof Refused && error.message === 'The row is already decided');
});

test('the detail of any other failure is not taken as a reason', async () => {
  reply = () => new Response('{"detail":"inside"}', { status: 500 });

  await assert.rejects(decide(7, 'reject'), (error) => !(error instanceof Refused));
});

test('the stored price of one day is asked for by fund and date', async () => {
  reply = () => new Response('[{"date":"2026-12-22","nav":"48.1200"}]', { status: 200 });

  assert.equal(await storedNav(119551, '2026-12-22'), '48.1200');
  assert.equal(calls[0].url, '/api/v1/marketdata/navs?scheme=119551&from=2026-12-22&to=2026-12-22');
});

test('a day without a stored price is null', async () => {
  assert.equal(await storedNav(119551, '2026-12-22'), null);
});

for (const status of [400, 404]) {
  test(`the reason of a ${status} is passed on`, async () => {
    reply = () => new Response('{"detail":"There is no such fund"}', { status });

    await assert.rejects(addSip({}), (error) => error instanceof Refused && error.message === 'There is no such fund');
  });
}

test('the portfolio is read from its own paths', async () => {
  await portfolioSummary();
  await portfolioHistory();
  await sips();
  await transactions();

  assert.deepEqual(
    calls.map((call) => call.url),
    ['summary', 'history', 'sips', 'transactions'].map((name) => `/api/v1/portfolio/${name}`),
  );
});

test('every change to the portfolio sends its method and the CSRF token', async () => {
  reply = () => new Response(null, { status: 204 });

  await addSip({ amount: '1' });
  await updateSip('s1', { amount: '2', endDate: null });
  await addTransaction({ amount: '3' });
  await updateTransaction('t1', { skipped: true });
  await deleteTransaction('t1');

  assert.deepEqual(
    calls.map((call) => [call.init.method, call.url, call.init.body]),
    [
      ['POST', '/api/v1/portfolio/sips', '{"amount":"1"}'],
      ['PUT', '/api/v1/portfolio/sips/s1', '{"amount":"2","endDate":null}'],
      ['POST', '/api/v1/portfolio/transactions', '{"amount":"3"}'],
      ['PUT', '/api/v1/portfolio/transactions/t1', '{"skipped":true}'],
      ['DELETE', '/api/v1/portfolio/transactions/t1', undefined],
    ],
  );
  for (const call of calls) {
    assert.equal(new Headers(call.init.headers).get('X-XSRF-TOKEN'), 'abc=123');
  }
});

test('a failure carries its status, so that a server fault can be told from a no', async () => {
  reply = () => new Response('', { status: 502 });

  await assert.rejects(addSip({}), (error) => error instanceof Failed && error.status === 502);
});

test('companies are listed up to the limit, added and changed with the CSRF token', async () => {
  await companies();
  await addCompany({ name: 'A' });
  await updateCompany('a/b', { name: 'B' });

  assert.deepEqual(
    calls.map((call) => [call.init.method, call.url, call.init.body]),
    [
      [undefined, '/api/v1/companies?limit=500', undefined],
      ['POST', '/api/v1/companies', '{"name":"A"}'],
      ['PUT', '/api/v1/companies/a%2Fb', '{"name":"B"}'],
    ],
  );
  for (const call of calls.slice(1)) {
    assert.equal(new Headers(call.init.headers).get('X-XSRF-TOKEN'), 'abc=123');
  }
});
