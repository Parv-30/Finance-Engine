import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { decide, heldRows, navSeries, post, Refused, searchSchemes, storedNav } from '../src/api.ts';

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
