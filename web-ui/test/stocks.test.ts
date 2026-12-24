import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import {
  acceptStatement,
  companyScore,
  companySite,
  importPrices,
  importSheets,
  readXbrl,
  rejectStatement,
  saveShortlist,
  scanInbox,
  screen,
  type CompanyScore,
  type Site,
} from '../src/api.ts';
import {
  actionBody,
  attention,
  canCollect,
  figureText,
  metricText,
  plainCheck,
  reasonText,
  rulesBody,
  rulesValues,
  siteBody,
  siteValues,
  waitingCount,
  withVerdict,
} from '../src/stocks.ts';

let calls: { url: string; init: RequestInit }[] = [];
let reply = () => new Response('{}', { status: 200 });

beforeEach(() => {
  calls = [];
  reply = () => new Response('{}', { status: 200 });
  globalThis.document = { cookie: 'XSRF-TOKEN=t' } as Document;
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), init: init ?? {} });
    return reply();
  };
});

test('the stock requests use their paths, methods and bodies', async () => {
  await companyScore('a', '2026-12-24');
  await scanInbox();
  await importSheets();
  await importPrices();
  await readXbrl('d1');
  await acceptStatement('s1', 'checked page 4');
  await rejectStatement('s2', null);
  await screen({ rules: 1 }, '2026-12-24');
  await saveShortlist('First', { rules: 1 }, '2026-12-24');

  assert.deepEqual(
    calls.map((call) => [call.init.method, call.url, call.init.body]),
    [
      [undefined, '/api/v1/companies/a/score?asOf=2026-12-24', undefined],
      ['POST', '/api/v1/filings/inbox-scan', undefined],
      ['POST', '/api/v1/filings/sheets-import', undefined],
      ['POST', '/api/v1/prices/import', undefined],
      ['POST', '/api/v1/documents/d1/read-xbrl', undefined],
      ['POST', '/api/v1/statements/s1/accept', '{"note":"checked page 4"}'],
      ['POST', '/api/v1/statements/s2/reject', '{"note":null}'],
      ['POST', '/api/v1/research/screen', '{"asOf":"2026-12-24","rules":{"rules":1}}'],
      ['POST', '/api/v1/research/shortlists', '{"name":"First","asOf":"2026-12-24","rules":{"rules":1}}'],
    ],
  );
});

test('a company without a site entry has none, and other failures are not taken for that', async () => {
  reply = () => new Response('{"detail":"The company has no site entry"}', { status: 404 });
  assert.equal(await companySite('a'), null);

  reply = () => new Response('', { status: 500 });
  await assert.rejects(companySite('a'));
});

test('money is shown in crore by moving the point, without rounding', () => {
  assert.equal(figureText('REVENUE', '1331', '10000000', 'INR'), '1,331');
  assert.equal(figureText('REVENUE', '110850', '100000', 'INR'), '1,108.5');
  assert.equal(figureText('TAX', '-702', '100000', 'INR'), '-7.02');
  assert.equal(figureText('CASH', '5', '1', 'INR'), '0.0000005');
  assert.equal(figureText('REVENUE', '123456789.10', '10000000', 'INR'), '12,34,56,789.1');
  assert.equal(figureText('REVENUE', '0', '1000', 'INR'), '0');
});

test('figures that are not money, or not rupees, are shown as reported', () => {
  assert.equal(figureText('EPS_BASIC', '17.28', '10000000', 'INR'), '17.28');
  assert.equal(figureText('NET_NPA_PERCENT', '1.2', '100000', 'INR'), '1.2');
  assert.equal(figureText('SHARES_OUTSTANDING', '100000000', '100000', 'INR'), '10,00,00,000');
  assert.equal(figureText('REVENUE', '12', '1000', 'USD'), '12 (USD, in units of 1000)');
});

test('a failed check is put in plain words', () => {
  assert.equal(
    plainCheck('total_assets is not equity, minority interest and liabilities'),
    'Everything the company has is not owners’ money, others’ share and what it owes',
  );
  assert.equal(
    plainCheck('profit_after_tax does not follow from profit before tax'),
    'Profit after tax does not follow from profit before tax',
  );
});

test('a measure carries its unit, and an unknown one stays unknown', () => {
  assert.equal(metricText('ROE', '20.00'), '20.00%');
  assert.equal(metricText('INTEREST_COVER', '10.00'), '10.00 times');
  assert.equal(metricText('PRICE_TO_EARNINGS', '20.00'), '20.00');
  assert.equal(metricText('ROE', null), null);
});

const score = (over: Partial<CompanyScore> = {}): CompanyScore => ({
  industry: 'GENERAL',
  basis: 'CONSOLIDATED',
  periodEnd: '2026-03-31',
  statementIds: [],
  price: null,
  metrics: [],
  components: { QUALITY: '1', GROWTH: '1', RISK: '1', VALUATION: '1' },
  overall: '1.00',
  knownMetrics: 8,
  totalMetrics: 8,
  warnings: [],
  staleFigures: false,
  stalePrice: false,
  capitalNotIncluded: false,
  badLoansCompanyAlone: false,
  badLoansStatementId: null,
  ...over,
});

test('the list says what needs attention, held and stale first', () => {
  assert.deepEqual(attention(score()), []);
  assert.deepEqual(
    attention(score({ warnings: ['STALE', 'STATEMENT_HELD', 'HIGH_DEBT'], stalePrice: true, overall: null })),
    ['Result held', 'Out of date', '1 warning', 'Figure missing'],
  );
  assert.deepEqual(attention(score({ industry: 'INSURER', overall: null })), ['Insurers are not scored']);
});

test('a screen reason says which rule or what was unknown', () => {
  assert.equal(
    reasonText({ kind: 'MINIMUM_SCORE', component: 'RISK', warning: null }),
    'Safety is below your minimum',
  );
  assert.equal(reasonText({ kind: 'SCORE_UNKNOWN', component: 'GROWTH', warning: null }), 'Growth is not known');
  assert.match(reasonText({ kind: 'WARNING_UNKNOWN', component: null, warning: 'REVENUE_DOWN' }), /^Not enough figures/);
});

test('rules are sent as the server reads them, with blank minimums left out', () => {
  const values = rulesValues();
  values.banks = false;
  values.minimums.RISK = '60';

  assert.deepEqual(rulesBody(values).body, {
    industries: ['GENERAL'],
    minimumScores: { RISK: '60' },
    excludedWarnings: ['STATEMENT_HELD', 'HIGH_DEBT'],
    excludeStale: true,
  });
});

test('a saved rule set fills the form and is sent back unchanged', () => {
  const rules = {
    industries: ['BANK', 'NBFC'] as const,
    minimumScores: { GROWTH: '10' },
    excludedWarnings: ['LOSS'] as const,
    excludeStale: false,
  };
  const saved = { ...rules, industries: [...rules.industries], excludedWarnings: [...rules.excludedWarnings] };

  assert.deepEqual(rulesBody(rulesValues(saved)).body, saved);
});

test('rules that include nothing, or a minimum out of range, are stopped', () => {
  const none = rulesValues();
  none.general = false;
  none.banks = false;
  assert.equal(rulesBody(none).problem, 'Include at least one kind of business.');

  const high = rulesValues();
  high.minimums.QUALITY = '101';
  assert.equal(rulesBody(high).problem, 'A minimum score is a number from 0 to 100.');
});

const SITE: Site = {
  companyId: 'a',
  listingUrl: 'https://investors.example.invalid/reports',
  documentHosts: ['files.example.invalid'],
  termsUrl: null,
  termsReadOn: '2026-11-05',
  termsNote: null,
  verdict: 'UNCLEAR',
  riskAcceptedOn: '2026-11-06',
  state: 'ACTIVE',
  blockedReason: null,
};

test('a site entry is replaced whole, keeping the day the risk was accepted', () => {
  assert.deepEqual(siteBody(siteValues(SITE), '2026-12-24', false).body, {
    listingUrl: SITE.listingUrl,
    documentHosts: ['files.example.invalid'],
    termsUrl: null,
    termsReadOn: '2026-11-05',
    termsNote: null,
    verdict: 'UNCLEAR',
    riskAcceptedOn: '2026-11-06',
    reactivate: false,
  });
  const fresh = { ...siteValues(), listingUrl: 'x', acceptRisk: true, hosts: 'a.example, b.example' };
  const body = siteBody(fresh, '2026-12-24', false).body as Record<string, unknown>;
  assert.equal(body.riskAcceptedOn, '2026-12-24');
  assert.deepEqual(body.documentHosts, ['a.example', 'b.example']);
  assert.equal(body.verdict, null);
  assert.equal(siteBody(siteValues(), '2026-12-24', false).problem, 'Type the investor page address.');
});

test('collecting is not offered for a site that may not be fetched', () => {
  assert.equal(canCollect(SITE), true);
  assert.equal(canCollect(null), false);
  assert.equal(canCollect({ ...SITE, state: 'BLOCKED' }), false);
  assert.equal(canCollect({ ...SITE, verdict: 'FORBIDDEN' }), false);
  assert.equal(canCollect({ ...SITE, riskAcceptedOn: null }), false);
});

test('a change to the shares sends only what its kind uses', () => {
  const values = {
    isin: 'INE000000001',
    exDate: '2025-08-01',
    kind: 'SPLIT' as const,
    ratioFrom: '10',
    ratioTo: '5',
    factor: '0.5',
    newIsin: '',
    sourceUrl: 'https://example.invalid/a',
  };
  assert.deepEqual(actionBody(values).body, {
    isin: 'INE000000001',
    exDate: '2025-08-01',
    kind: 'SPLIT',
    ratioFrom: '10',
    ratioTo: '5',
    factor: null,
    newIsin: null,
    sourceUrl: 'https://example.invalid/a',
  });
  const merger = actionBody({ ...values, kind: 'MERGER' }).body as Record<string, unknown>;
  assert.deepEqual([merger.ratioFrom, merger.ratioTo, merger.factor], [null, null, '0.5']);
  assert.equal(actionBody({ ...values, exDate: '' }).problem, 'Give the date it took effect.');
});

test('the menu counts everything waiting, and says when there may be more', () => {
  assert.equal(waitingCount([{ open: 0, full: false }]), null);
  assert.equal(
    waitingCount([
      { open: 2, full: false },
      { open: 1, full: false },
    ]),
    '3',
  );
  assert.equal(waitingCount([{ open: 200, full: true }]), '200+');
});

test('accepting the risk is cleared once the verdict is no longer unclear', () => {
  const accepted = siteValues(SITE);

  assert.equal(withVerdict(accepted, 'ALLOWED').acceptRisk, false);
  assert.equal(withVerdict(accepted, 'FORBIDDEN').acceptRisk, false);
  assert.equal(withVerdict(withVerdict(accepted, 'ALLOWED'), 'UNCLEAR').acceptRisk, false);
  assert.equal(withVerdict(accepted, 'UNCLEAR').acceptRisk, true);
});

test('a change to the shares needs the source web address', () => {
  const values = {
    isin: 'INE000000001',
    exDate: '2025-08-01',
    kind: 'DIVIDEND' as const,
    ratioFrom: '',
    ratioTo: '',
    factor: '',
    newIsin: '',
    sourceUrl: ' ',
  };

  assert.equal(actionBody(values).problem, 'Type the source web address: it is required.');
});
