import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import {
  decide,
  jobName,
  loadJobs,
  pastLine,
  plainError,
  plainReason,
  whatWentWrong,
  type Repair,
} from '../src/engineApi.ts';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let pages: Record<string, (props: any) => any>;

before(async () => {
  server = await pageServer();
  pages = (await server.ssrLoadModule('/src/Engine.tsx')) as typeof pages;
});

after(() => server.close());

let calls: string[] = [];
let reply: (url: string) => Response;
const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status });

beforeEach(() => {
  calls = [];
  globalThis.document = { cookie: 'XSRF-TOKEN=abc' } as Document;
  globalThis.fetch = async (url, init) => {
    calls.push(`${init?.method ?? 'GET'} ${String(url)}`);
    return reply(String(url));
  };
});

const evidence = (ok = true) => ({
  layout: 'LATEST',
  oldHeader: 'Scheme Code;Net Asset Value;Date',
  newHeader: 'Code,<b>Price</b>,Day',
  separator: ',',
  dateFormat: 'DD_MMM_YYYY',
  columns: [{ field: 'nav', column: 2, heading: '<b>Price</b>' }],
  checks: [
    { name: 'identity', passed: 1204, of: 1204, ok: true },
    { name: 'prices', passed: 0, of: 0, ok: true },
    { name: 'names', passed: ok ? 10 : 3, of: 10, ok },
  ],
  samples: [
    { schemeCode: 1, name: 'Example Flexi Cap', storedDate: '2026-12-29', storedNav: '74.68', newDate: '2026-12-30', newNav: '74.91' },
  ],
});

const repair = (parts: Partial<Repair> = {}): Repair => ({
  id: 'r1',
  runId: 'run1',
  workflowName: 'marketdata.nav-collection',
  stepName: 'load-latest',
  status: 'PROPOSED',
  proposedBy: 'MODEL',
  reason: null,
  evidence: evidence(),
  createdAt: '2026-12-30T06:00:00Z',
  decidedAt: null,
  ...parts,
});

const card = (props: object = {}) => ({
  repair: repair(),
  asking: null,
  blocked: false,
  onAsk: () => undefined,
  onDecide: () => undefined,
  ...props,
});

test('a proposed fix shows sample prices, every check and what changed, as plain text', () => {
  const page = html(pages.RepairCard, card());

  for (const words of [
    'The fund price file changed shape',
    'stopped on 30 Dec 2026',
    'Suggested by AI, checked by the app.',
    'Example Flexi Cap',
    '₹ 74.68 on 29 Dec 2026',
    '₹ 74.91 on 30 Dec 2026',
    'All 3 checks passed',
    '1,204 of 1,204',
    'Nothing to compare',
    'What changed in the file',
    'Code,&lt;b&gt;Price&lt;/b&gt;,Day',
    'column 2',
  ]) {
    assert.ok(page.includes(words), words);
  }
  assert.ok(!page.includes('<b>Price'));
});

test('the first click only asks, and the second decides', () => {
  const asked: unknown[] = [];
  const decided: unknown[] = [];
  const props = (asking: string | null) =>
    card({ asking, onAsk: (value: unknown) => asked.push(value), onDecide: (value: unknown) => decided.push(value) });

  const first = buttons(pages.RepairCard(props(null)));
  assert.ok(!first.has('Yes, approve'));
  first.get('Approve the fix')!();
  first.get('Reject')!();
  assert.deepEqual(asked, ['approve', 'reject']);
  assert.deepEqual(decided, []);

  assert.match(html(pages.RepairCard, props('approve')), /Use this way of reading the file from now on\? It cannot be undone here\./);
  buttons(pages.RepairCard(props('approve'))).get('Yes, approve')!();
  assert.match(html(pages.RepairCard, props('reject')), /Reject this fix\? The app will not suggest one for this file shape again/);
  buttons(pages.RepairCard(props('reject'))).get('Yes, reject')!();
  buttons(pages.RepairCard(props('reject'))).get('Cancel')!();
  assert.deepEqual(decided, ['approve', 'reject']);
  assert.equal(asked.at(-1), null);
});

test('a failed check, or no details, is never an all clear and cannot be approved', () => {
  const failed = card({ repair: repair({ evidence: evidence(false) }) });
  const page = html(pages.RepairCard, failed);

  assert.match(page, /1 of 3 checks failed/);
  assert.doesNotMatch(page, /checks passed/);
  assert.ok(!buttons(pages.RepairCard(failed)).has('Approve the fix'));
  for (const missing of [null, {}, { ...evidence(), checks: [] }]) {
    const none = card({ repair: repair({ evidence: missing as never }) });
    assert.match(html(pages.RepairCard, none), /could not be shown/);
    assert.ok(!buttons(pages.RepairCard(none)).has('Approve the fix'));
  }
});

test('an approval says what happens next, and one decided elsewhere says so', async () => {
  reply = () => new Response('', { status: 202 });
  assert.equal(await decide('r1', 'approve'), 'Approved. The failed job is tried again if it is still failed.');
  reply = () => new Response(null, { status: 204 });
  assert.match(await decide('r1', 'reject'), /^Rejected\./);
  assert.deepEqual(calls, ['POST /api/v1/repairs/r1/approve', 'POST /api/v1/repairs/r1/reject']);

  reply = () => json({ detail: 'The repair is not waiting for a decision' }, 409);
  await assert.rejects(decide('r1', 'approve'), { name: 'Error', message: 'This was already decided.' });
});

const waiting = (value: Repair[] | null, failed = false) =>
  html(pages.Waiting, { from: { value, failed }, blocked: false, onDecide: () => undefined });

test('repairs that could not be checked never read as nothing waiting', () => {
  assert.match(waiting([]), /Nothing is waiting for you\./);
  for (const page of [waiting(null, true), waiting([], true)]) {
    assert.match(page, /Repairs could not be checked\. This is not an all clear\./);
    assert.doesNotMatch(page, /Nothing is waiting/);
  }
  assert.doesNotMatch(waiting(null), /Nothing is waiting/);
  assert.match(waiting([repair({ status: 'APPLIED' })]), /Nothing is waiting/);
});

const failedJobs = (jobs: object | null, dead: object[] | null, jobsFailed = false, deadFailed = false) =>
  html(pages.FailedJobs, {
    jobs: { value: jobs, failed: jobsFailed },
    dead: { value: dead, failed: deadFailed },
    blocked: false,
    onRetryRun: () => undefined,
    onRetryDelivery: () => undefined,
  });

test('nothing has failed is said only when everything was checked', () => {
  const none = { runs: [], unchecked: [] };

  assert.match(failedJobs(none, []), /Nothing has failed\./);
  for (const page of [
    failedJobs(null, [], true),
    failedJobs(none, null, false, true),
    failedJobs(none, [], false, true),
    failedJobs({ runs: [], unchecked: ['marketdata.nav-reload'] }, []),
  ]) {
    assert.match(page, /not an all clear/);
    assert.doesNotMatch(page, /Nothing has failed/);
  }
  assert.doesNotMatch(failedJobs(null, null), /Nothing has failed/);
});

test('a failed job and a failed update are named plainly, each with Try again', () => {
  const run = { id: 'run1', workflowName: 'filings.collect-site', status: 'FAILED', createdAt: '2026-12-28T06:00:00Z', finishedAt: null };
  const update = { eventId: 'e1', consumer: 'portfolio.allot', lastError: 'boom', failedAt: '2026-12-29T06:00:00Z' };
  const page = failedJobs({ runs: [run], unchecked: [] }, [update]);

  assert.match(page, /Company website check.*failed 28 Dec 2026.*Try again.*What went wrong/s);
  assert.match(page, /An update between parts of the app.*failed 29 Dec 2026.*Try again/s);
  assert.doesNotMatch(page, /collect-site|portfolio\.allot/);
});

test('failed jobs are those with no later success, and a job that cannot be read is named', async () => {
  const run = (id: string, status: string, createdAt: string) => ({ id, workflowName: 'x', status, createdAt, finishedAt: createdAt });
  reply = (url) => {
    if (url === '/api/v1/workflows') {
      return json([{ name: 'filings.read-pdf' }, { name: 'research.explain' }]);
    }
    if (url.includes('research.explain')) {
      return json({}, 500);
    }
    return json(
      url.includes('status=FAILED')
        ? [run('new', 'FAILED', '2026-12-30T00:00:00Z'), run('old', 'FAILED', '2026-12-01T00:00:00Z')]
        : [run('ok', 'SUCCEEDED', '2026-12-10T00:00:00Z')],
    );
  };

  const jobs = await loadJobs();

  assert.deepEqual(jobs.runs.map((found) => found.id), ['new']);
  assert.deepEqual(jobs.unchecked, ['research.explain']);
});

test('what went wrong is the error of the step that gave up', async () => {
  reply = () => json({ run: {}, steps: [{ status: 'SUCCEEDED', lastError: 'earlier' }, { status: 'DEAD', lastError: 'the one' }] });

  assert.equal(await whatWentWrong('run1'), 'the one');
});

test('jobs have plain names, never the internal ones', () => {
  const names = {
    'marketdata.nav-collection': 'daily price download',
    'marketdata.nav-backfill': 'price history download',
    'marketdata.nav-reload': 'price reload',
    'filings.collect-site': 'company website check',
    'filings.read-pdf': 'report reading',
    'filings.risk-notes': 'risk notes',
    'research.explain': 'company explanation',
    'engine.repair': 'repair check',
    'made.up': 'another job',
  };

  for (const [internal, plain] of Object.entries(names)) {
    assert.equal(jobName(internal), plain);
  }
});

test('reasons are put in plain words, and past repairs take one line each', () => {
  assert.match(plainReason('The model refused the request'), /The AI would not answer/);
  assert.equal(
    plainReason('Failed checks: names (3 of 10), price column (1 of 2)'),
    'The new way of reading the file did not pass these checks: fund names match (3 of 10); only one column can be the price (2 could be).',
  );
  assert.equal(plainReason('Something new'), 'Something new');
  assert.equal(plainReason(null), 'No reason was given');

  assert.equal(pastLine(repair({ status: 'APPLIED' })), 'Approved by you');
  assert.equal(pastLine(repair({ status: 'REJECTED' })), 'Rejected by you');
  assert.equal(pastLine(repair({ status: 'RETRIED' })), 'Tried again by itself');
  assert.match(pastLine(repair({ status: 'NOT_REPAIRABLE', reason: 'The saved file is missing' })), /^Could not be fixed: /);
});

test('what went wrong is told in plain words, never with a class name', () => {
  assert.equal(plainError(null), 'Nothing was recorded.');
  assert.equal(
    plainError('com.financeengine.engine.api.PermanentStepException: The stored NAV file is missing'),
    'The stored NAV file is missing',
  );
  assert.match(plainError('java.net.ConnectException'), /could not reach/);
  assert.match(plainError('java.net.http.HttpTimeoutException: request timed out'), /took too long/);
  assert.match(plainError('Timed out after PT3M'), /took too long/);
  assert.match(plainError('Lease expired before an outcome was recorded'), /app stopped/);
  assert.match(plainError('org.springframework.dao.DataIntegrityViolationException: PreparedStatementCallback'), /database/);
  for (const raw of ['java.lang.IllegalStateException: x', 'a.b.SomeError', 'java.lang.NullPointerException']) {
    assert.doesNotMatch(plainError(raw), /Exception|Error|java|a\.b/);
  }
  assert.equal(plainError('The job was cancelled'), 'The job was cancelled');
});

test('a failed price download says that Try again reads the same saved file', () => {
  const run = { id: 'run1', workflowName: 'marketdata.nav-collection', status: 'FAILED', createdAt: '2026-12-28T06:00:00Z', finishedAt: null };

  assert.match(failedJobs({ runs: [run], unchecked: [] }, []), /same saved file.*Run now/s);
  assert.doesNotMatch(failedJobs({ runs: [{ ...run, workflowName: 'filings.collect-site' }], unchecked: [] }, []), /Run now/);
});
