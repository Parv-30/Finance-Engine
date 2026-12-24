import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';
import { plainSendProblem, pickedPages, sendableReports } from '../src/analysis.ts';
import { notesPreview, Refused, requestNotes } from '../src/api.ts';

let server: ViteDevServer;
let pages: Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  pages = (await server.ssrLoadModule('/src/NotesPage.tsx')) as typeof pages;
});

after(() => server.close());

const html = (component: ComponentType<any>, props: object) => renderToStaticMarkup(createElement(component, props));

const report = { id: 'd1', originalName: 'annual.pdf', kind: 'ANNUAL_REPORT', status: 'STORED' };
const preview = {
  documentId: 'd1',
  pages: [3, 4],
  instructions: 'Quote at least <five> words.',
  text: '=== page 3 ===\nDebt <b>may</b> rise.\n',
  contentHash: 'h',
  siteVerdict: 'FORBIDDEN',
  termsNote: 'No copying.',
};

test('only a stored PDF marked as a report or results can be picked', () => {
  const rows = [
    report,
    { ...report, id: 'd2', kind: 'FINANCIAL_RESULTS', originalName: 'results.PDF' },
    { ...report, id: 'd3', kind: 'UNKNOWN' },
    { ...report, id: 'd4', status: 'LISTED' },
    { ...report, id: 'd5', originalName: 'figures.xml' },
  ];

  assert.deepEqual(sendableReports(rows as any).map((row) => row.id), ['d1', 'd2']);
});

test('pages are picked as numbers and ranges, at most twenty', () => {
  assert.deepEqual(pickedPages('41, 43-44'), { pages: [41, 43, 44] });
  assert.equal(pickedPages('1-20').pages!.length, 20);
  for (const text of ['', ' ', '1-21', '1-19, 30, 31', 'x', '0', '5-4']) {
    assert.match(pickedPages(text).problem!, /at most 20/, text);
  }
});

test('all the report text that would be sent is shown before the owner confirms, as plain text', () => {
  const page = html(pages.SendNotesCheck, { preview, name: 'annual.pdf', blocked: false, onSend: () => undefined, onCancel: () => undefined });

  for (const words of ['Check before sending', 'NVIDIA', 'annual.pdf', 'pages 3, 4', '=== page 3 ===\nDebt &lt;b&gt;may&lt;/b&gt; rise.', 'forbid', 'No copying.', 'The instructions', 'Quote at least &lt;five&gt; words.', 'The report text', 'Send this text', 'Cancel']) {
    assert.ok(page.includes(words), words);
  }
});

test('a note shows its quote, document and page link, and marks its topic and summary as written by AI', () => {
  const note = { id: 'n1', documentId: 'd1', topic: 'Debt <i>', quote: 'The debt <b> may rise.', page: 3, summary: 'It may rise.', model: 'made-up-model', promptVersion: '1', createdAt: '2026-06-30T10:15:30Z' };

  const page = html(pages.NoteList, { notes: [note], documents: [report] });

  for (const words of ['Topic and summary written by AI', 'Debt &lt;i&gt;', 'The debt &lt;b&gt; may rise.', 'It may rise.', 'annual.pdf', 'href="/api/v1/documents/d1/pages/3/image"', 'page 3', 'made-up-model', '30 Jun 2026']) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(!page.includes('not kept'));
  const some = html(pages.NoteList, { notes: [{ ...note, dropped: 2 }], documents: [report] });
  assert.match(some, /2 other notes from the same request failed the engine’s checks and were not kept/);
  assert.ok(html(pages.NoteList, { notes: [], documents: [] }).includes('No notes yet'));
});

test('a run is told of while it works and when it ends', () => {
  assert.ok(html(pages.NotesRunNote, { status: 'RUNNING' }).includes('updates by itself'));
  assert.ok(html(pages.NotesRunNote, { status: 'FAILED' }).includes('No notes were kept'));
  const cut = html(pages.NotesRunNote, { status: 'FAILED', lastError: 'The model call failed: the reply was cut off at the output token limit' });
  assert.match(cut, /No notes were kept: the model’s reply was cut off/);
  assert.ok(html(pages.NotesRunNote, { status: 'SUCCEEDED' }).includes('Finished'));
});

test('a changed text is said in the owner’s words', () => {
  assert.match(plainSendProblem(new Refused('The text changed since it was previewed')), /nothing was sent/);
});

test('the preview names the pages, and only the confirmed pages and hash are sent', async (t) => {
  const sent: [string, RequestInit][] = [];
  t.mock.method(globalThis, 'fetch', async (url: string, init: RequestInit) => {
    sent.push([url, init]);
    return new Response(JSON.stringify({ runId: 'r1' }), { status: 200 });
  });
  Object.assign(globalThis, { document: { cookie: 'XSRF-TOKEN=t' } });
  t.after(() => Reflect.deleteProperty(globalThis, 'document'));

  await notesPreview('d1', [3, 4]);
  await requestNotes('d1', [3, 4], 'abc');

  assert.equal(sent[0][0], '/api/v1/documents/d1/notes/preview?pages=3,4');
  assert.equal(sent[1][0], '/api/v1/documents/d1/notes');
  assert.equal(sent[1][1].method, 'POST');
  assert.equal(sent[1][1].body, '{"pages":[3,4],"contentHash":"abc"}');
});
