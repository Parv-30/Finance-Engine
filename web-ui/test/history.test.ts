import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { addSip, addTransaction } from '../src/api.ts';
import { html, pageServer } from './pages.ts';

let server: ViteDevServer;
let page: Record<string, (props: any) => any>;
let saving: { failures: (resendable: boolean) => (error: unknown) => { blocked: boolean; message: string } };

before(async () => {
  server = await pageServer();
  page = (await server.ssrLoadModule('/src/EntryHistory.tsx')) as typeof page;
  saving = (await server.ssrLoadModule('/src/usePortfolio.ts')) as unknown as typeof saving;
});

after(() => server.close());

test('a new SIP or entry is sent with the key of its form, so that sending again adds nothing', async () => {
  const sent: { url: string; headers: Record<string, string> }[] = [];
  const before = { fetch: globalThis.fetch, document: (globalThis as any).document };
  (globalThis as any).document = { cookie: 'XSRF-TOKEN=t' };
  globalThis.fetch = (async (url: string, init: { headers: Record<string, string> }) => {
    sent.push({ url, headers: init.headers });
    return new Response('{}', { status: 201 });
  }) as typeof fetch;
  try {
    await addSip({}, 'key-1');
    await addTransaction({}, 'key-2');
  } finally {
    globalThis.fetch = before.fetch;
    (globalThis as any).document = before.document;
  }

  assert.deepEqual(sent.map((one) => one.headers['Idempotency-Key']), ['key-1', 'key-2']);
});

test('after no answer, only a form that cannot add twice may be sent again', async () => {
  // The errors must be the classes the page itself was given.
  const { Failed, Refused } = await server.ssrLoadModule('/src/api.ts');
  assert.equal(saving.failures(false)(new Failed(500)).blocked, true);
  const resend = saving.failures(true)(new TypeError('network'));
  assert.equal(resend.blocked, false);
  assert.match(resend.message, /will not be added twice/);
  assert.equal(saving.failures(true)(new Refused('No')).message, 'No');
  assert.match(saving.failures(true)(new Failed(403)).message, /was not saved/);
});

test('once a try got no answer, a later refusal never says that nothing was saved', async () => {
  const { Failed, Refused } = await server.ssrLoadModule('/src/api.ts');
  const failed = saving.failures(true);
  failed(new Failed(500));

  for (const error of [new Failed(401), new Failed(403), new Refused('A date is wrong.')]) {
    const { message } = failed(error);
    assert.match(message, /may (or may not )?have been saved/);
    assert.match(message, /check the list/i);
    assert.doesNotMatch(message, /was not saved|reload the page and try/i);
  }
  assert.match(failed(new Refused('A date is wrong.')).message, /^A date is wrong\./);
});

const row = { amount: '1000', tradeDate: '2026-01-05', status: 'PENDING', units: null, payment: null, schemeCode: '101' };

test('the history says in plain words who changed what, newest first', () => {
  const shown = html(page.HistoryList, {
    changes: [
      { at: '2026-01-05T06:00:00Z', action: 'CREATED', automatic: false, before: null, after: row },
      {
        at: '2026-01-06T06:00:00Z',
        action: 'CHANGED',
        automatic: true,
        before: row,
        after: { ...row, status: 'ALLOTTED', units: '80.000' },
      },
    ],
  });

  assert.match(shown, /Changed by the app[\s\S]*Added by you/);
  assert.match(shown, /Units: none \u2192 80\.000/);
  assert.match(shown, /Status: Waiting for a price \u2192 Counted/);
  assert.match(shown, /Amount: \u20B9 1,000/);
  assert.doesNotMatch(shown, /schemeCode|101|ALLOTTED/);
});

test('an entry with no history says so', () => {
  assert.match(html(page.HistoryList, { changes: [] }), /No changes are recorded/);
});
