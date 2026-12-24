import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';

let server: ViteDevServer;
let pages: Record<string, ComponentType<any>>;
const load = async (path: string) => (await server.ssrLoadModule(path)) as Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  pages = await load('/src/Reports.tsx');
});

after(() => server.close());

const html = (component: ComponentType<any>, props: object) => renderToStaticMarkup(createElement(component, props));

const statement = (over: object) => ({
  id: 's1',
  companyId: 'c1',
  periodEnd: '2026-03-31',
  months: 12,
  basis: 'CONSOLIDATED',
  revision: 1,
  audited: null,
  currency: 'INR',
  unitScale: '10000000',
  documentId: 'd1',
  origin: 'PDF',
  publishedOn: null,
  recordedAt: '2026-05-28T10:00:00Z',
  status: 'HELD',
  holdReasons: ['cash has no second witness'],
  decisionNote: null,
  figures: [{ item: 'CASH', value: '74.00', page: 89, tag: null, context: null }],
  acceptedBy: null,
  evidence: [],
  ...over,
});
const checked = statement({ status: 'ACCEPTED', acceptedBy: 'CHECKS', evidence: ['cash: in a sum that holds'] });
const read = {
  id: 'r1',
  documentId: 'd1',
  periodEnd: '2026-03-31',
  basis: 'CONSOLIDATED',
  pages: { balanceSheet: [89], profitAndLoss: [88] },
  status: 'HELD',
  problems: [],
  readerVersion: '3',
  runId: 'x',
  createdAt: '2026-05-28T10:00:00Z',
  statementId: 's1',
};
const line = {
  item: 'CASH',
  section: 'BALANCE_SHEET',
  page: 89,
  text: 'Cash <b> 74.00 66.00',
  currentToken: '74.00',
  previousToken: '66.00',
  value: '74.00',
  unitScale: '10000000',
  problem: null,
};
const detail = { read, lines: [line], unmatched: [{ ...line, item: null, value: null, text: 'Goodwill 1.00 2.00' }] };
const file = { id: 'd1', companyId: 'c1', originalName: 'demo.pdf', status: 'STORED' };
const company = { id: 'c1', name: 'Demo Foods' };
const reading = (value: object) => html(pages.ReadingView, { company, detail, statement: value, document: file });


test('a reading that waits says why, links each figure to its page and offers the decision', () => {
  const page = reading(statement({}));

  for (const words of ['Waiting for you', 'Nothing else confirms “Cash”', 'Goodwill 1.00 2.00', 'Accept with note', 'Download as sheet']) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(page.includes('href="#/companies/c1/reports/r1/figures/0"'));
  assert.ok(!page.includes('Passed'));
});

test('a reading accepted by the checks is marked with its evidence and can still be rejected', () => {
  const page = reading(checked);

  for (const words of ['Accepted by checks', 'Why it was accepted', 'Cash: inside a sum that adds up', 'Passed', 'Reject']) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(!page.includes('Accept with note'));
});

test('the page view shows the drawn picture and the printed line as text', () => {
  const page = html(pages.FigureView, { company, detail, document: file, index: 0 });

  assert.ok(page.includes('src="/api/v1/documents/d1/pages/89/image"'));
  assert.ok(page.includes('Cash &lt;b&gt; 74.00 66.00'));
  assert.ok(page.includes('line 1 of 1'));
});

test('the saved reports of a company offer reading only for stored PDF files', () => {
  const documents = [
    file,
    { ...file, id: 'd2', originalName: 'filing.xml' },
    { ...file, id: 'd3', originalName: 'listed.pdf', status: 'LISTED' },
  ];
  const page = html(pages.ReportList, { company, documents, reads: [read], statements: [checked] });

  assert.ok(page.includes('demo.pdf'));
  assert.ok(!page.includes('filing.xml') && !page.includes('listed.pdf'));
  assert.equal(page.split('Read figures').length, 2);
  assert.ok(page.includes('Accepted by checks'));
  assert.ok(page.includes('href="#/companies/c1/reports/r1"'));
});

test('the company figures mark a PDF result the checks accepted, never as accepted by the owner', async () => {
  const history = await load('/src/CompanyHistory.tsx');
  const score = { statementIds: ['s1'], basis: 'CONSOLIDATED' };

  const page = html(history.Figures, { score, statements: [checked], documents: [file] });

  assert.ok(page.includes('Accepted by checks'));
  assert.ok(page.includes('Cash: inside a sum that adds up'));
  assert.ok(!page.includes('Accepted by you'));
});

test('a held PDF result is not called a results file', async () => {
  const held = await load('/src/HeldCompanies.tsx');

  const page = html(held.HeldStatements, { rows: [statement({})] });

  assert.ok(page.includes('from a PDF report'));
  assert.ok(!page.includes('a results file'));
  assert.ok(page.includes('href="/api/v1/documents/d1/pages/89/image"'));
});

test('the collection note no longer says numbers are not read from PDFs', async () => {
  const collection = await load('/src/Collection.tsx');

  const page = html(collection.Collection, { companyId: 'c1' });

  assert.ok(!page.includes('does not read numbers'));
  assert.ok(page.includes('href="#/companies/c1/reports"'));
});

const standing = 'read from a PDF by code: held until the owner decides';

test('the standing reason of a PDF result is not called a failed check', async () => {
  const history = await load('/src/CompanyHistory.tsx');
  const score = { statementIds: ['s1'], basis: 'CONSOLIDATED' };
  const shown = (holdReasons: string[]) =>
    html(history.Figures, {
      score,
      statements: [statement({ status: 'ACCEPTED', acceptedBy: 'OWNER', decisionNote: 'Looked', holdReasons })],
      documents: [file],
    });

  assert.ok(!shown([standing]).includes('failed a check'));
  assert.ok(shown([standing, 'revenue is missing']).includes('failed a check'));
});

test('why a result was held stays on the screen after it is decided', () => {
  for (const [status, acceptedBy] of [['ACCEPTED', 'OWNER'], ['REJECTED', null]]) {
    const page = reading(statement({ status, acceptedBy, holdReasons: [standing, 'cash has no second witness'] }));

    assert.ok(page.includes('Why it was held'), String(status));
    assert.ok(page.includes('Nothing else confirms “Cash”'), String(status));
    assert.ok(!page.includes('Why this waits for you') && !page.includes('so you decide'), String(status));
  }
});

test('a result rejected after the checks accepted it says so', () => {
  const words = 'rejected afterwards';

  assert.ok(reading(statement({ ...checked, status: 'REJECTED' })).includes(words));
  assert.ok(!reading(checked).includes(words));
});

test('a damaged address is answered, not thrown', () => {
  const page = html(pages.Reports, { company, below: 'reports/%' });

  assert.ok(page.includes('There is no such reading'));
});

test('a running read is asked about again whether or not the last request was answered', (t) => {
  t.mock.timers.enable({ apis: ['setInterval'] });
  let asked = 0;
  const stop = (pages.keepAsking as unknown as (waiting: boolean, again: () => void) => (() => void) | undefined)(true, () => asked++);

  t.mock.timers.tick(9000);
  assert.equal(asked, 3);
  stop!();
  t.mock.timers.tick(9000);
  assert.equal(asked, 3);
});

test('going to the top gives React nothing back, though the browser answers scrollTo with a promise', (t) => {
  const calls: unknown[][] = [];
  Object.assign(globalThis, { window: { scrollTo: (...at: unknown[]) => (calls.push(at), Promise.resolve()) } });
  t.after(() => Reflect.deleteProperty(globalThis, 'window'));

  assert.equal((pages.toTop as unknown as () => unknown)(), undefined);
  assert.deepEqual(calls, [[0, 0]]);
});
