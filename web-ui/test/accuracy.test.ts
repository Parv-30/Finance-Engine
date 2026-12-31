import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';

let server: ViteDevServer;
let pages: Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  pages = (await server.ssrLoadModule('/src/Accuracy.tsx')) as Record<string, ComponentType<any>>;
});

after(() => server.close());

const counts = { correct: 30, wrong: 3, missing: 3, total: 36 };
const wrong = {
  companyId: 'c1',
  company: 'Demo <b> Foods',
  periodEnd: '2026-03-31',
  basis: 'CONSOLIDATED',
  item: 'CASH',
  read: '47.00',
  readUnitScale: '10000000',
  xbrl: '740000000',
  xbrlUnitScale: '1',
  documentId: 'd1',
  page: 89,
  byChecks: false,
};
const version = (over: object = {}) => ({
  readerVersion: '3',
  statements: 2,
  statementsAccepted: 1,
  figures: 24,
  figuresAccepted: 11,
  figuresJudged: 13,
  uncheckedAccepted: 0,
  filesNotRead: 0,
  reading: counts,
  companies: [{ companyId: 'c1', name: 'Demo Foods', reading: counts }],
  items: [{ item: 'CASH', reading: { correct: 0, wrong: 1, missing: 1, total: 2 } }],
  wrongAccepted: [],
  ...over,
});
const report = (over: object = {}) => ({
  currentVersion: '3',
  switchedOnVersion: '',
  filesNotRead: 0,
  yearsHeldXbrl: 0,
  versions: [version()],
  ...over,
});
const html = (value: object, chosen = '3') =>
  renderToStaticMarkup(createElement(pages.AccuracyView, { report: value, chosen, onChoose: () => {} }));
const text = (value: object, chosen?: string) =>
  html(value, chosen)
    .replace(/<!-- -->|<[^>]+>/g, ' ')
    .replace(/\s+/g, ' ');

test('the counts are shown as the engine gave them, each with what it is out of', () => {
  const page = text(report());
  assert.match(page, /Wrong figures the checks could accept 0 target: none/);
  assert.match(page, /Out of 13 figures they could accept/);
  assert.match(page, /Results accepted without you 1 of 2/);
  assert.match(page, /Figures accepted without you 11 of 24/);
  assert.match(page, /Figures read correctly 30 of 36/);
  assert.match(page, /Demo Foods 30 3 3/);
  assert.match(page, /Cash [^0-9]*0 1 1/);
  assert.match(page, /Off/);
});

test('a wrong accepted figure is named, in crore on both sides, with its page', () => {
  const taken = [{ ...wrong, byChecks: true }];
  const page = report({ switchedOnVersion: '3', versions: [version({ wrongAccepted: taken })] });
  assert.match(text(page), /Wrong figures the checks could accept 1 target: none/);
  assert.match(text(page), /read 47(\.00)?, the data file says 74(\.00)?\./);
  assert.match(text(page), /The checks accepted it/);
  assert.match(html(page), /href="\/api\/v1\/documents\/d1\/pages\/89\/image"/);
  assert.match(html(page), /Demo &lt;b&gt; Foods/);
  assert.match(text(page), /On for version 3/);
  assert.match(text(report({ versions: [version({ wrongAccepted: [wrong] })] })), /The checks could accept it\./);
});

test('no accepted figure is not shown as a clean result', () => {
  const page = text(report({ versions: [version({ statementsAccepted: 0, figuresAccepted: 0, figuresJudged: 0 })] }));
  assert.doesNotMatch(page, /target: none/);
  assert.match(page, /no figure could be accepted, so there is nothing to judge/);
});

test('a version that has not been measured says so, and figures with nothing to compare are told', () => {
  const stale = report({ currentVersion: '4', switchedOnVersion: '3', filesNotRead: 2 });
  assert.match(text(stale, '4'), /Version 4 has not been measured/);
  assert.match(text(stale, '4'), /not the current one, so nothing is accepted automatically/);
  assert.doesNotMatch(text(stale, '4'), /target: none/);
  assert.match(text(stale, '4'), /2 files? /);
  assert.match(text(stale, '3'), /target: none/);
  const unchecked = text(report({ versions: [version({ uncheckedAccepted: 2 })] }));
  assert.match(unchecked, /2 figures that could be accepted are not in the data file/);
  assert.match(text(report({ versions: [] })), /Version 3 has not been measured/);
});

test('what the wrong count leaves out stands beside it', () => {
  const page = text(report({ yearsHeldXbrl: 1, versions: [version({ filesNotRead: 3 })] }));
  assert.match(page, /target: none .*3 files with a data file for the year are not read by this version/);
  assert.match(page, /1 result is left out because its data file is waiting for your review/);
  const one = text(report({ versions: [version({ filesNotRead: 1 })] }));
  assert.match(one, /1 file with a data file for the year is not read/);
  assert.doesNotMatch(text(report()), /not read|left out/);
  assert.match(text(report({ versions: [], yearsHeldXbrl: 2 })), /2 results are left out/);
});

test('unread files stand against the figures read correctly', () => {
  const page = text(report({ versions: [version({ filesNotRead: 2 })] }));
  assert.match(page, /Figures read correctly 30 of 36 including every figure of 2 files not read/);
  assert.match(page, /2 files with a data file for the year are not read by this version.*count as missing/);
  const one = text(report({ versions: [version({ filesNotRead: 1 })] }));
  assert.match(one, /30 of 36 including every figure of 1 file not read/);
  assert.doesNotMatch(text(report()), /including every figure/);
  // With no counts at all there is nothing for them to be missing from.
  assert.doesNotMatch(text(report({ versions: [], filesNotRead: 2 })), /count as missing/);
});

test('a wrong figure shows even where coverage has none accepted', () => {
  const none = version({ statementsAccepted: 0, figuresAccepted: 0, wrongAccepted: [wrong] });
  const page = text(report({ versions: [none] }));
  assert.match(page, /could accept 1 target: none/);
});

test('a wrong figure the checks did accept is warned of whichever version is shown', () => {
  const taken = version({ readerVersion: '2', wrongAccepted: [{ ...wrong, byChecks: true }] });
  const page = report({ versions: [version(), taken] });
  for (const chosen of ['3', '2']) {
    assert.match(text(page, chosen), /The checks have accepted a wrong figure \(reader version 2\)/);
  }
  assert.match(text(report({ currentVersion: '4', versions: [taken] }), '4'), /have accepted a wrong figure/);
  const onlyCould = report({ versions: [version(), version({ readerVersion: '2', wrongAccepted: [wrong] })] });
  assert.doesNotMatch(text(onlyCould, '3'), /have accepted a wrong figure/);
});
