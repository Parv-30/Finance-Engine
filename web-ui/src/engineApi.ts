import { get, post, Refused } from './api.ts';

export interface Evidence {
  layout: 'LATEST' | 'HISTORY';
  oldHeader: string;
  newHeader: string;
  separator: string;
  dateFormat: string;
  columns: { field: string; column: number; heading: string }[];
  checks: { name: string; passed: number; of: number; ok: boolean }[];
  samples: { schemeCode: number; name: string; storedDate: string; storedNav: string; newDate: string; newNav: string }[];
}

export interface Repair {
  id: string;
  runId: string;
  workflowName: string;
  stepName: string;
  status: 'PROPOSED' | 'APPLIED' | 'REJECTED' | 'NOT_REPAIRABLE' | 'RETRIED';
  proposedBy: 'RULES' | 'MODEL' | null;
  reason: string | null;
  evidence: Evidence | null;
  createdAt: string;
  decidedAt: string | null;
}

export interface Run {
  id: string;
  workflowName: string;
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  createdAt: string;
  finishedAt: string | null;
}

export interface DeadUpdate {
  eventId: string;
  consumer: string;
  lastError: string | null;
  failedAt: string;
}

export const DAILY_DOWNLOAD = 'marketdata.nav-collection';
export const LIST_LIMIT = 200;
export const FAILED_LIMIT = 20;

const JOBS: Record<string, string> = {
  [DAILY_DOWNLOAD]: 'daily price download',
  'marketdata.nav-backfill': 'price history download',
  'marketdata.nav-reload': 'price reload',
  'filings.collect-site': 'company website check',
  'filings.read-pdf': 'report reading',
  'filings.risk-notes': 'risk notes',
  'research.explain': 'company explanation',
  'engine.repair': 'repair check',
};

export const jobName = (workflow: string) => JOBS[workflow] ?? 'another job';

export const loadRepairs = (signal?: AbortSignal) => get<Repair[]>(`/api/v1/repairs?limit=${LIST_LIMIT}`, signal);

export const loadDead = (signal?: AbortSignal) => get<DeadUpdate[]>(`/api/v1/events/dead?limit=${LIST_LIMIT}`, signal);

export const loadRecent = (signal?: AbortSignal) => get<Run[]>('/api/v1/runs?limit=20', signal);

export const loadLatestDownload = (signal?: AbortSignal) =>
  get<Run[]>(`/api/v1/runs?workflow=${DAILY_DOWNLOAD}&limit=1`, signal);

export interface FailedJobList {
  runs: Run[];
  /** The jobs whose runs could not be read. */
  unchecked: string[];
}

/** Failed runs with no later success of the same job. */
export async function loadJobs(signal?: AbortSignal): Promise<FailedJobList> {
  const workflows = await get<{ name: string }[]>('/api/v1/workflows', signal);
  const runs = (name: string, status: string, limit: number) =>
    get<Run[]>(`/api/v1/runs?workflow=${encodeURIComponent(name)}&status=${status}&limit=${limit}`, signal);
  const answers = await Promise.allSettled(
    workflows.map(async ({ name }) => {
      const [failed, succeeded] = await Promise.all([runs(name, 'FAILED', FAILED_LIMIT), runs(name, 'SUCCEEDED', 1)]);
      const since = succeeded.length === 0 ? 0 : Date.parse(succeeded[0].createdAt);
      return failed.filter((run) => Date.parse(run.createdAt) > since);
    }),
  );
  return {
    runs: answers.flatMap((answer) => (answer.status === 'fulfilled' ? answer.value : [])),
    unchecked: workflows.filter((_, index) => answers[index].status === 'rejected').map(({ name }) => name),
  };
}

export async function whatWentWrong(runId: string, signal?: AbortSignal): Promise<string | null> {
  const detail = await get<{ steps: { status: string; lastError: string | null }[] }>(
    `/api/v1/runs/${encodeURIComponent(runId)}`,
    signal,
  );
  return detail.steps.find((step) => step.status === 'DEAD')?.lastError ?? null;
}

const PLAIN_ERRORS: [RegExp, string][] = [
  [/^Timed out after|Timeout/, 'It took too long and was stopped.'],
  [/^Lease expired/, 'The app stopped while doing this, for example because the computer was turned off.'],
  [/(IO|Connect|UnknownHost|Socket|HttpStatus)\w*Exception/, 'The app could not reach the website, or could not read a file.'],
  [/SQL|DataAccess|DataIntegrity|Transaction\w*Exception|\.dao\./, 'The database could not read or save the information.'],
];

/** The server records errors as Java writes them. Only the sentences it wrote itself are shown as they are. */
export function plainError(error: string | null): string {
  if (error === null) {
    return 'Nothing was recorded.';
  }
  const [, type, message] = /^((?:[\w$]+\.)+[\w$]+)(?::\s*([\s\S]*))?$/.exec(error) ?? [];
  if (message && /(PermanentStep|StepDeferred)Exception$/.test(type)) {
    return message;
  }
  // Only the type and the app's own wording are matched: another message may mention anything.
  const known = PLAIN_ERRORS.find(([pattern]) => pattern.test(type ?? error));
  if (known) {
    return known[1];
  }
  return type ? 'The app ran into a problem it did not expect.' : error;
}

export async function decide(id: string, decision: 'approve' | 'reject'): Promise<string> {
  try {
    await post(`/api/v1/repairs/${encodeURIComponent(id)}/${decision}`);
  } catch (error) {
    throw error instanceof Refused ? new Refused('This was already decided.') : error;
  }
  return decision === 'approve'
    ? 'Approved. The failed job is tried again if it is still failed.'
    : 'Rejected. Nothing was changed.';
}

export const retryRun = (id: string) => post(`/api/v1/runs/${encodeURIComponent(id)}/retry`);

export const retryUpdate = (update: DeadUpdate) =>
  post(`/api/v1/events/dead/${encodeURIComponent(update.eventId)}/${encodeURIComponent(update.consumer)}/retry`);

export const startDownload = () => post(`/api/v1/workflows/${DAILY_DOWNLOAD}/runs`);

const CHECKS: Record<string, string> = {
  size: 'Enough rows in the file',
  'held rows': 'Rows that read cleanly',
  identity: 'Fund codes (ISIN) match what is stored',
  names: 'Fund names match',
  prices: 'Prices equal those stored for the same date',
  'recent prices': 'Prices close to the last stored price',
  dates: 'Dates are possible',
  'new dates': 'Nothing older than what is stored',
  'price column': 'Only one column can be the price',
};

export const checkName = (name: string) => CHECKS[name] ?? name;

const count = (number: number) => number.toLocaleString('en-IN');

export function checkResult({ name, passed, of }: Evidence['checks'][number]): string {
  if (name === 'size') {
    return `${count(passed)} rows, at least ${count(of)} needed`;
  }
  if (name === 'price column') {
    return of === 1 ? 'Yes' : `${count(of)} could be`;
  }
  return of === 0 ? 'Nothing to compare' : `${count(passed)} of ${count(of)}`;
}

const REASONS: Record<string, string> = {
  'This step cannot be repaired': 'The app has no way to repair this part of the job.',
  'The download failed in a way that will not pass': 'The download failed, and trying again would not help.',
  'There is no saved file to examine': 'There is no saved file to look at.',
  'The saved file is missing': 'The saved file is no longer there.',
  'The file does not look like a table of prices': 'What was downloaded does not look like a list of prices.',
  'This header already has a reading profile': 'The app already has a way to read this file shape, so the cause is something else.',
  'You turned down a fix for this header': 'You rejected a fix for this file shape before.',
  'A fix for this header is already waiting for you': 'A fix for this file shape is already waiting for you.',
  'The model gave no usable answer for this header and is not asked again':
    'The AI gave no usable answer for this file shape, and is not asked again.',
  'The columns are not known by name and AI is not set up': 'The column names are new, and AI is not set up.',
  'The model refused the request': 'The AI would not answer.',
  'The dates are in no known day-first format': 'The dates are written in a way the app does not know.',
  'The layout of the file has not changed': 'The shape of the file has not changed, so the cause is something else.',
  'There are no stored prices to compare the file with': 'There are no stored prices to test a new way of reading against.',
  'It failed again after its one automatic retry': 'It was tried again once by itself, and failed again.',
};

/** The server's reasons are its own words; one not listed here is shown as it is. */
export function plainReason(reason: string | null): string {
  if (reason === null) {
    return 'No reason was given';
  }
  const failed = /^Failed checks: (.*)$/.exec(reason);
  if (failed) {
    const checks = failed[1].replace(/([a-z ]+) \((\d+) of (\d+)\)/g, (_, name: string, passed: string, of: string) => {
      const plain = checkName(name.trim()).replace(/^./, (first) => first.toLowerCase());
      const result = name.trim() === 'price column' ? `${of} could be` : `${passed} of ${of}`;
      return `${name.startsWith(' ') ? ' ' : ''}${plain} (${result})`;
    });
    return `The new way of reading the file did not pass these checks: ${checks.replaceAll(', ', '; ')}.`;
  }
  return REASONS[reason] ?? reason;
}

const PAST = {
  PROPOSED: 'Waiting for you',
  APPLIED: 'Approved by you',
  REJECTED: 'Rejected by you',
  RETRIED: 'Tried again by itself',
  NOT_REPAIRABLE: 'Could not be fixed',
};

export function pastLine(repair: Repair): string {
  return repair.status === 'NOT_REPAIRABLE' ? `${PAST.NOT_REPAIRABLE}: ${plainReason(repair.reason)}` : PAST[repair.status];
}
