import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { confirmPayments } from '../src/api.ts';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let page: Record<string, (props: any) => any>;

before(async () => {
  server = await pageServer();
  page = (await server.ssrLoadModule('/src/Unconfirmed.tsx')) as typeof page;
});

after(() => server.close());

const seen = { count: 2, amount: '10000.00', ids: ['a', 'b'] };

const view = (props: object = {}) => ({
  unconfirmed: seen,
  asked: null,
  blocked: false,
  onAsk: () => undefined,
  onConfirm: () => undefined,
  ...props,
});

test('nothing is said when every payment is confirmed', () => {
  assert.equal(html(page.UnconfirmedView, view({ unconfirmed: { count: 0, amount: '0', ids: [] } })), '');
});

test('the unconfirmed amount is shown, and confirming asks first, then sends what was seen', () => {
  const asked: unknown[] = [];
  const sent: string[][] = [];
  const props = view({ onAsk: (next: unknown) => asked.push(next), onConfirm: (ids: string[]) => sent.push(ids) });

  assert.match(html(page.UnconfirmedView, props), /₹ 10,000\.00 of the money invested is not yet confirmed/);
  buttons(page.UnconfirmedView(props)).get('Confirm all')!();
  assert.deepEqual(asked, [seen]);
  assert.deepEqual(sent, []);

  // what is listed has since changed, but the question and the request keep to what was asked about
  const asking = { ...props, asked: seen, unconfirmed: { count: 3, amount: '15000.00', ids: ['a', 'b', 'c'] } };
  const shown = html(page.UnconfirmedView, asking);
  assert.match(shown, /2 SIP payments, ₹ 10,000\.00 in total/);
  assert.match(shown, /Only confirm if your bank shows these debits/);
  buttons(page.UnconfirmedView(asking)).get('Yes, confirm')!();
  assert.deepEqual(sent, [['a', 'b']]);
  buttons(page.UnconfirmedView(asking)).get('Cancel')!();
  assert.deepEqual(asked, [seen, null]);
});

test('one payment is not called payments', () => {
  const one = { count: 1, amount: '5000.00', ids: ['a'] };

  assert.match(html(page.UnconfirmedView, view({ unconfirmed: one, asked: one })), /1 SIP payment, /);
});

test('the ids are sent with the CSRF token', async () => {
  const calls: { url: string; init: RequestInit }[] = [];
  globalThis.document = { cookie: 'XSRF-TOKEN=t' } as Document;
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), init: init ?? {} });
    return new Response(null, { status: 204 });
  };

  await confirmPayments(['a', 'b']);

  assert.equal(calls[0].url, '/api/v1/portfolio/transactions/confirm');
  assert.equal(calls[0].init.method, 'POST');
  assert.equal(new Headers(calls[0].init.headers).get('X-XSRF-TOKEN'), 't');
  assert.equal(calls[0].init.body, '{"ids":["a","b"]}');
});

const answering = (status: number) => {
  globalThis.document = { cookie: '' } as Document;
  globalThis.fetch = async () => new Response('{"detail":"There is no such transaction"}', { status });
};

test('a refusal closes the question and says where the payments are listed', async () => {
  answering(409);
  let closed = 0;

  await assert.rejects(page.confirmSeen(['a'], () => closed++), {
    name: 'Error',
    message: /Nothing was confirmed.*Entries on the Investments page/,
  });
  assert.equal(closed, 1);
});

test('a failure that is not a refusal leaves the question open', async () => {
  answering(500);
  let closed = 0;

  await assert.rejects(page.confirmSeen(['a'], () => closed++), /500/);
  assert.equal(closed, 0);
});
