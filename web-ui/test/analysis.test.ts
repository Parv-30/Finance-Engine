import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';
import { modelNotice, plainSendProblem } from '../src/analysis.ts';
import { companyExplanation, Refused, requestExplanation } from '../src/api.ts';

let server: ViteDevServer;
let pages: Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  pages = (await server.ssrLoadModule('/src/ExplanationPage.tsx')) as typeof pages;
});

after(() => server.close());

const html = (component: ComponentType<any>, props: object) => renderToStaticMarkup(createElement(component, props));
const state = { configured: true, model: 'made-up-model', callsToday: 3, dailyLimit: 100, pausedUntil: null };
const now = new Date('2026-06-30T10:00:00Z');

test('a model that cannot be asked is explained in plain words', () => {
  assert.equal(modelNotice(state, now), null);
  assert.match(modelNotice({ ...state, configured: false }, now)!, /switched off.*still shown/);
  assert.match(modelNotice({ ...state, pausedUntil: '2026-06-30T10:10:00Z' }, now)!, /^Paused after failures/);
  assert.equal(modelNotice({ ...state, pausedUntil: '2026-06-30T09:00:00Z' }, now), null);
  assert.match(modelNotice({ ...state, callsToday: 100 }, now)!, /limit of 100 requests is used up/);
});

test('everything that would be sent is shown before the owner confirms, as plain text', () => {
  const preview = { instructions: 'Explain <b>plainly</b>.', text: 'Company: Alpha\nrevenue: 1.00', contentHash: 'h' };

  const page = html(pages.SendCheck, { preview, blocked: false, onSend: () => undefined, onCancel: () => undefined });

  for (const words of ['Check before sending', 'NVIDIA', 'Explain &lt;b&gt;plainly&lt;/b&gt;.', 'Company: Alpha\nrevenue: 1.00', 'Send this text', 'Cancel']) {
    assert.ok(page.includes(words), words);
  }
});

test('the text is marked as written by AI, and as out of date when the figures changed', () => {
  const explanation = { asOf: '2026-06-30', text: 'One <i>.\n\nTwo.', model: 'made-up-model', createdAt: '2026-06-30T10:15:30Z', outOfDate: false };

  const page = html(pages.Written, { explanation });

  for (const words of ['Written by AI', '<p>One &lt;i&gt;.</p>', '<p>Two.</p>', '30 Jun 2026', 'made-up-model', 'Not advice']) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(!page.includes('Out of date'));
  assert.ok(html(pages.Written, { explanation: { ...explanation, outOfDate: true } }).includes('Out of date'));
  assert.ok(html(pages.Written, { explanation: null }).includes('No explanation has been written yet'));
});

test('a run is told of while it works and when it fails', () => {
  assert.ok(html(pages.RunNote, { status: 'RUNNING' }).includes('updates by itself'));
  assert.ok(html(pages.RunNote, { status: 'FAILED' }).includes('No explanation was written'));
  assert.equal(html(pages.RunNote, { status: 'SUCCEEDED' }), '');
});

test('a failed run says whether it was cut off, too slow or did not pass the checks', () => {
  const failed = (lastError: string | null) => html(pages.RunNote, { status: 'FAILED', lastError });
  assert.match(failed('x.PermanentStepException: The model call failed: the reply was cut off at the output token limit (HTTP 200)'), /cut off/);
  assert.match(failed('x.ModelUnavailableException: The model call failed: the model did not answer in time'), /did not answer in time/);
  assert.match(failed('x.PermanentStepException: The reply failed the checks: it holds a number that is not in the data'), /failed the engine’s checks/);
  const other = failed('x.ModelUnavailableException: The model call failed: the service failed (HTTP 500)');
  assert.match(other, /could not answer/);
  assert.doesNotMatch(other, /cut off|in time|checks/);
});

test('a changed preview is said in the owner’s words', () => {
  assert.match(plainSendProblem(new Refused('The figures have changed since the preview')), /nothing was sent/);
  assert.equal(plainSendProblem(new Refused('The model is off or not set up')), 'The model is off or not set up');
  assert.match(plainSendProblem(new TypeError('network')), /only sent once/);
});

test('no explanation yet is not a failure, and only the confirmed hash is sent', async (t) => {
  const sent: [string, RequestInit][] = [];
  let answer = new Response(JSON.stringify({ detail: 'There is no explanation of this company' }), { status: 404 });
  t.mock.method(globalThis, 'fetch', async (url: string, init: RequestInit) => {
    sent.push([url, init]);
    return answer;
  });
  Object.assign(globalThis, { document: { cookie: 'XSRF-TOKEN=t' } });
  t.after(() => Reflect.deleteProperty(globalThis, 'document'));

  assert.equal(await companyExplanation('c1'), null);
  answer = new Response(JSON.stringify({ runId: 'r1' }), { status: 202 });
  assert.deepEqual(await requestExplanation('c1', 'abc'), { runId: 'r1' });

  assert.equal(sent[1][0], '/api/v1/companies/c1/explanation');
  assert.equal(sent[1][1].method, 'POST');
  assert.equal(sent[1][1].body, '{"contentHash":"abc"}');
});
