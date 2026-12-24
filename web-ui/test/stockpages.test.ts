import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';

// Node cannot read TSX, so the build tool turns the pages into something it can.
let server: ViteDevServer;
let scores: Record<string, ComponentType<any>>;
let history: Record<string, ComponentType<any>>;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  scores = (await server.ssrLoadModule('/src/ScoreView.tsx')) as typeof scores;
  history = (await server.ssrLoadModule('/src/CompanyHistory.tsx')) as typeof history;
});

after(() => server.close());

const score = {
  industry: 'BANK',
  basis: 'CONSOLIDATED',
  periodEnd: '2026-03-31',
  statementIds: ['s1'],
  price: null,
  metrics: [{ metric: 'CAPITAL_ADEQUACY', value: null, score: null }],
  components: { QUALITY: '60.00', GROWTH: null, RISK: '80.00', VALUATION: '68.75' },
  overall: null,
  knownMetrics: 6,
  totalMetrics: 8,
  warnings: ['STATEMENT_HELD', 'STALE'],
  staleFigures: true,
  stalePrice: true,
  capitalNotIncluded: true,
  badLoansCompanyAlone: false,
  badLoansStatementId: null,
};

const html = (component: ComponentType<any>, props: object) => renderToStaticMarkup(createElement(component, props));

test('unknown, stale, held and the capital note are all on the screen', () => {
  const page = html(scores.ScoreSummary, { score });

  for (const words of ['Not known', '6 of 8', 'out-of-date figures', 'Price is out of date', 'waiting for your decision', 'leaves out capital strength']) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(!html(scores.ScoreSummary, { score: { ...score, capitalNotIncluded: false } }).includes('capital strength'));
});

test('an insurer is said not to be scored', () => {
  assert.match(html(scores.ScoreSummary, { score: { ...score, industry: 'INSURER' } }), /Insurers are not scored/);
});

test('figures are shown in crore from the statements of the score, and a missing one is unknown', () => {
  const statement = (id: string, figures: object[]) => ({
    id,
    periodEnd: '2026-03-31',
    revision: 1,
    audited: true,
    currency: 'INR',
    unitScale: '100000',
    documentId: 'd',
    publishedOn: null,
    recordedAt: '2026-05-28T10:00:00Z',
    holdReasons: [],
    decisionNote: null,
    figures,
  });
  const statements = [
    statement('s1', [{ item: 'PROFIT_AFTER_TAX', value: '17280', page: 4, tag: null, context: null }]),
    statement('other', [{ item: 'PROFIT_AFTER_TAX', value: '99900', page: 4, tag: null, context: null }]),
  ];

  const table = html(history.Figures, { score, statements, documents: [] });
  assert.ok(table.includes('172.8'));
  assert.ok(!table.includes('999'));
  assert.match(html(history.Business, { score, statements }), /Unknown/);
});

test('the company page shows where a company-alone bad-loan figure came from, not as a year', () => {
  const statement = (id: string, figures: object[]) => ({
    id,
    periodEnd: '2026-03-31',
    revision: 1,
    audited: true,
    currency: 'INR',
    unitScale: '100000',
    documentId: id,
    publishedOn: null,
    recordedAt: '2026-05-28T10:00:00Z',
    holdReasons: [],
    decisionNote: null,
    figures,
  });
  const statements = [
    statement('s1', [{ item: 'ADVANCES', value: '5', page: 2 }]),
    statement('own', [{ item: 'NET_NPA_PERCENT', value: '1.25', page: 7 }]),
  ];
  const shown = (value: object) => html(history.Figures, { score: value, statements, documents: [] });
  const flagged = shown({ ...score, badLoansCompanyAlone: true, badLoansStatementId: 'own' });

  assert.match(flagged, /except the bad loans figure/);
  assert.match(flagged, /company alone.*<button[^>]*>1\.25/);
  assert.equal(flagged.split('<th>').length, shown(score).split('<th>').length);
  assert.ok(!shown(score).includes('except'));
  assert.ok(!shown(score).includes('1.25'));
});

const load = async (path: string) => (await server.ssrLoadModule(path)) as Record<string, ComponentType<any>>;

const entry = { companyId: 'c1', companyName: 'Sample Bank', reasons: [], score: { ...score, overall: '71.00' } };

test('a lender’s total carries the capital note in the company list and the shortlist rows', async () => {
  const companies = await load('/src/Companies.tsx');
  const shortlist = await load('/src/Shortlist.tsx');
  const without = { ...entry.score, capitalNotIncluded: false };

  assert.match(html(companies.ScoreCell, { score: entry.score }), /71\.00.*Capital strength not included/);
  assert.ok(!html(companies.ScoreCell, { score: without }).includes('Capital strength'));
  const row = (props: object) => html(shortlist.Entry, props).split('</summary>')[0];
  assert.match(row({ entry }), /71\.00.*Capital strength not included/);
  assert.ok(!row({ entry: { ...entry, score: without } }).includes('Capital strength'));
});

test('a bad-loan figure for the company alone is said wherever the capital note shows', async () => {
  const companies = await load('/src/Companies.tsx');
  const shortlist = await load('/src/Shortlist.tsx');
  const words = 'Bad loans figure is for the company alone, without its subsidiaries';
  const alone = { ...entry.score, capitalNotIncluded: false, badLoansCompanyAlone: true };
  const pages = (value: object) => [
    html(scores.ScoreSummary, { score: value }),
    html(companies.ScoreCell, { score: value }),
    ...html(shortlist.Entry, { entry: { ...entry, score: value } }).split('</summary>'),
  ];

  for (const page of pages(alone)) {
    assert.ok(page.includes(words), page);
  }
  for (const page of pages(entry.score)) {
    assert.ok(!page.includes(words), page);
  }
});

test('a saved shortlist shows the date and the rules that produced it', async () => {
  const shortlist = await load('/src/Shortlist.tsx');
  const result = {
    asOf: '2026-05-28',
    scorecardVersion: '1',
    rules: { industries: ['BANK'], minimumScores: { RISK: '60' }, excludedWarnings: ['HIGH_DEBT'], excludeStale: true },
    passed: [],
    failed: [],
    notJudged: [],
  };

  const page = html(shortlist.SavedView, { result });

  for (const words of ['Judged as of 28 May 2026', 'Included: Bank', 'Safety at least 60', 'Debt is more than twice', 'out-of-date figures or price']) {
    assert.ok(page.includes(words), words);
  }
});

test('no screen input can be changed while a screen runs', async () => {
  const shortlist = await load('/src/Shortlist.tsx');
  const inside = createElement('input');

  assert.match(html(shortlist.ScreenInputs, { running: true, children: inside }), /^<fieldset[^>]* disabled=""[^>]*><input\/><\/fieldset>$/);
  assert.ok(!html(shortlist.ScreenInputs, { running: false, children: inside }).includes('disabled'));
});

test('the risk can be ticked only while the terms are unclear', async () => {
  const { SiteForm } = (await server.ssrLoadModule('/src/Collection.tsx')) as Record<string, ComponentType<any>>;
  const tick = (verdict: string | null) => {
    const site = verdict && { listingUrl: 'https://a.example', documentHosts: [], verdict, riskAcceptedOn: null };
    const page = html(SiteForm, { companyId: 'c1', site, onSaved: () => undefined, onCancel: () => undefined });
    return page.match(/<input type="checkbox"[^>]*>/)![0];
  };

  for (const verdict of [null, 'ALLOWED', 'FORBIDDEN']) {
    assert.ok(tick(verdict).includes('disabled'), String(verdict));
  }
  assert.ok(!tick('UNCLEAR').includes('disabled'));
});
