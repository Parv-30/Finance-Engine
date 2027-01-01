import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';

// Node cannot read TSX, so the build tool turns the page into something it can.
let server: ViteDevServer;
let page: Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  page = (await server.ssrLoadModule('/src/TopFunds.tsx')) as typeof page;
});

after(() => server.close());

const ready = {
  state: 'READY',
  asOf: '2026-12-23',
  categories: ['Large Cap'],
  excluded: { SHORT_HISTORY: 41 },
  unclassified: 3,
  funds: [
    {
      position: 1,
      schemeCode: 7,
      name: '<b>Made up fund</b>',
      category: 'Large Cap',
      categoryRank: 2,
      categorySize: 9,
      score: '87.50',
      return5y: '12.30',
      return3y: '-1.05',
      worstFall: '23.00',
      completeness: '99.60',
      volatility: '14.44',
      lowestYearReturn: '-20.00',
      middleYearReturn: '8.20',
      recoveryDays: 183,
    },
  ],
};

const view = (ranking: object) => renderToStaticMarkup(createElement(page.RankingView, { ranking }));

test('the page starts with four group tabs and a category choice', () => {
  const html = renderToStaticMarkup(createElement(page.TopFunds));

  for (const tab of ['Equity', 'Hybrid', 'Debt', 'Index and other']) {
    assert.match(html, new RegExp(`aria-pressed="(true|false)"[^>]*>${tab}<`));
  }
  assert.doesNotMatch(html, /Up to 20 funds|will earn|What this list cannot tell you/);
  assert.match(html, /<select/);
});

test('a ranking shows its date, every figure as it was sent', () => {
  const html = view(ready);

  assert.match(html, /23 Dec 2026/);
  for (const figure of ['87.50', '+ 12.30%', '\u2212 1.05%', '23.00%', '99.60%', '2 of 9']) {
    assert.ok(html.includes(figure), figure);
  }
  assert.match(html, /What is Completeness/);
});

test('no date is claimed for a list with no fund in it', () => {
  assert.doesNotMatch(view({ ...ready, funds: [] }), /prices up to/);
});

test('a fund also shows how bumpy it was and how long a fall took to win back', () => {
  const html = view(ready);

  for (const fact of ['Volatility 14.44%', 'lowest -20.00%, middle 8.20%', 'Time to recover: 183 days']) {
    assert.ok(html.includes(fact), fact);
  }
  assert.match(html, /What is Volatility/);
});

test('a fund name is shown as text', () => {
  assert.ok(view(ready).includes('&lt;b&gt;Made up fund&lt;/b&gt;'));
});

test('without the history there is no ranking and no date, only why', () => {
  const html = view({ ...ready, state: 'HISTORY_NOT_LOADED', asOf: null, funds: [] });

  assert.match(html, /not loaded/);
  assert.doesNotMatch(html, /Score/);
});

test('a ready ranking with no fund says so', () => {
  assert.match(view({ ...ready, funds: [] }), /No fund could be ranked/);
});

test('the funds left out are not listed', () => {
  for (const html of [view(ready), view({ ...ready, funds: [] })]) {
    assert.doesNotMatch(html, /Left out|by reason|41/);
  }
});
