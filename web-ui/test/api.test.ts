import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { navSeries, post, searchSchemes } from '../src/api.ts';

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
