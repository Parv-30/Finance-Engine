import { useState } from 'react';
import { formatDate, formatNav } from './format.ts';
import {
  checkName,
  checkResult,
  DAILY_DOWNLOAD,
  decide,
  FAILED_LIMIT,
  jobName,
  loadDead,
  loadJobs,
  loadLatestDownload,
  loadRecent,
  loadRepairs,
  pastLine,
  plainError,
  retryRun,
  retryUpdate,
  startDownload,
  whatWentWrong,
  type DeadUpdate,
  type Evidence,
  type FailedJobList,
  type Repair,
  type Run,
} from './engineApi.ts';
import { Loaded, Section } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { useLoad } from './useLoad.ts';
import { useReloadable, useSend, type Reloadable } from './usePortfolio.ts';

type Decision = 'approve' | 'reject';

const day = (instant: string) => formatDate(localDate(new Date(instant)));
const capital = (text: string) => text.replace(/^./, (first) => first.toUpperCase());

export function Engine() {
  const repairs = useReloadable(loadRepairs);
  const jobs = useReloadable(loadJobs);
  const dead = useReloadable(loadDead);
  const latest = useReloadable(loadLatestDownload);
  // Kept here, because a decided repair is gone from the list once it is loaded again.
  const [notice, setNotice] = useState<string | null>(null);
  const { blocked, problem, send } = useSend(() => undefined);
  const act = (request: () => Promise<string>) => {
    setNotice(null);
    send(async () => setNotice(await request()));
  };
  const started = (request: () => Promise<unknown>) => () =>
    request().then(() => 'Started. Reload the page in a moment to see how it went.');

  return (
    <>
      <h1>Engine</h1>
      <p className="lab">The jobs the app runs by itself, such as the daily price download.</p>
      {notice && <p role="status">{notice}</p>}
      {problem && <p role="alert">{problem}</p>}
      <Waiting from={repairs} blocked={blocked} onDecide={(id, decision) => act(() => decide(id, decision))} />
      <FailedJobs
        jobs={jobs}
        dead={dead}
        blocked={blocked}
        onRetryRun={(id) => act(started(() => retryRun(id)))}
        onRetryDelivery={(update) => act(started(() => retryUpdate(update)))}
      />
      <div className="job">
        <span>Daily price download</span>
        <span className="lab">{lastRun(latest)}</span>
        <button type="button" className="act" disabled={blocked} onClick={() => act(started(startDownload))}>
          Run now
        </button>
      </div>
      <Section title="Recent jobs">
        <Recent />
      </Section>
      <Section title="Past repairs">
        <Past from={repairs} />
      </Section>
    </>
  );
}

const STATUS = { RUNNING: 'still running', SUCCEEDED: 'done', FAILED: 'failed' };

function lastRun(latest: Reloadable<Run[]>): string {
  if (latest.failed) {
    return 'The last run could not be checked.';
  }
  if (!latest.value) {
    return 'Checking\u2026';
  }
  const run = latest.value[0];
  return run ? `Last run ${day(run.createdAt)}, ${STATUS[run.status]}` : 'Never run';
}

interface WaitingProps {
  from: Reloadable<Repair[]>;
  blocked: boolean;
  onDecide: (id: string, decision: Decision) => void;
}

export function Waiting({ from, blocked, onDecide }: WaitingProps) {
  const [asking, setAsking] = useState<{ id: string; decision: Decision } | null>(null);
  const proposed = from.value?.filter((repair) => repair.status === 'PROPOSED');

  return (
    <>
      <h3>Waiting for you</h3>
      {from.failed && <p role="alert">Repairs could not be checked. This is not an all clear.</p>}
      {!from.failed && !proposed && (
        <p className="lab" role="status">
          Checking&hellip;
        </p>
      )}
      {!from.failed && proposed?.length === 0 && <p>Nothing is waiting for you.</p>}
      {proposed?.map((repair) => (
        <RepairCard
          key={repair.id}
          repair={repair}
          asking={asking?.id === repair.id ? asking.decision : null}
          blocked={blocked}
          onAsk={(decision) => setAsking(decision && { id: repair.id, decision })}
          onDecide={(decision) => {
            setAsking(null);
            onDecide(repair.id, decision);
          }}
        />
      ))}
    </>
  );
}

const QUESTIONS = {
  approve: { words: 'Use this way of reading the file from now on? It cannot be undone here.', yes: 'Yes, approve' },
  reject: {
    words: 'Reject this fix? The app will not suggest one for this file shape again, and prices stay stopped until the app is updated.',
    yes: 'Yes, reject',
  },
};

interface CardProps {
  repair: Repair;
  /** What was clicked and waits to be confirmed. */
  asking: Decision | null;
  blocked: boolean;
  onAsk: (decision: Decision | null) => void;
  onDecide: (decision: Decision) => void;
}

/** Has no state of its own, so that what each click does can be tested. */
export function RepairCard({ repair, asking, blocked, onAsk, onDecide }: CardProps) {
  const evidence = repair.evidence?.checks?.length && repair.evidence.samples && repair.evidence.columns ? repair.evidence : null;
  const failed = evidence?.checks.filter((check) => !check.ok).length;

  return (
    <article className="card">
      <h2>The fund price {evidence?.layout === 'HISTORY' ? 'history ' : ''}file changed shape</h2>
      <p>
        The download stopped on {day(repair.createdAt)}. A new way of reading the file has been worked out and tested.{' '}
        {repair.proposedBy === 'MODEL' ? 'Suggested by AI, checked by the app.' : 'Worked out and checked by the app.'}
      </p>
      {evidence ? (
        <Proof evidence={evidence} failed={failed ?? 0} />
      ) : (
        <p role="alert">The details of this fix could not be shown, so it cannot be approved.</p>
      )}
      {asking ? (
        <div className="confirm" role="group" aria-label="Confirm your decision">
          <p>{QUESTIONS[asking].words}</p>
          <div className="actions">
            <button type="button" className="act fill" disabled={blocked} onClick={() => onDecide(asking)}>
              {QUESTIONS[asking].yes}
            </button>
            <button type="button" className="act" onClick={() => onAsk(null)}>
              Cancel
            </button>
          </div>
        </div>
      ) : (
        <div className="actions">
          {failed === 0 && (
            <button type="button" className="act fill" disabled={blocked} onClick={() => onAsk('approve')}>
              Approve the fix
            </button>
          )}
          <button type="button" className="act" disabled={blocked} onClick={() => onAsk('reject')}>
            Reject
          </button>
        </div>
      )}
    </article>
  );
}

const FIELDS: Record<string, string> = {
  scheme_code: 'Fund code',
  isin_growth: 'ISIN (growth or payout)',
  isin_reinvestment: 'ISIN (reinvestment)',
  name: 'Fund name',
  plan: 'Plan',
  option: 'Option',
  nav: 'Price',
  date: 'Date',
};

const SEPARATORS: Record<string, string> = { ';': 'semicolons', ',': 'commas', '|': 'upright bars', '\t': 'tabs' };

const DATES: Record<string, string> = {
  DD_MMM_YYYY: '31-Dec-2026',
  DD_MMM_YYYY_SLASH: '31/Dec/2026',
  DD_MMM_YYYY_SPACE: '31 Dec 2026',
  DD_MM_YYYY_DASH: '31-12-2026',
  DD_MM_YYYY_SLASH: '31/12/2026',
  DD_MM_YYYY_DOT: '31.12.2026',
  ISO: '2026-12-31',
  YYYY_MM_DD_SLASH: '2026/12/31',
};

function Proof({ evidence, failed }: { evidence: Evidence; failed: number }) {
  return (
    <>
      <div className="row sample-prices head">
        <span>Fund</span>
        <span>Stored price</span>
        <span>Newly read price</span>
      </div>
      {evidence.samples.slice(0, 5).map((sample) => (
        <div key={sample.schemeCode} className="row sample-prices">
          <span>{sample.name}</span>
          <span data-name="Stored price">
            {formatNav(sample.storedNav)} on {formatDate(sample.storedDate)}
          </span>
          <span data-name="Newly read price">
            {formatNav(sample.newNav)} on {formatDate(sample.newDate)}
          </span>
        </div>
      ))}
      {failed > 0 && (
        <p className="warnbox" role="alert">
          {failed} of {evidence.checks.length} checks failed, so this fix cannot be approved.
        </p>
      )}
      <details className="entry" open={failed > 0}>
        <summary>{failed > 0 ? 'The checks' : `All ${evidence.checks.length} checks passed`}</summary>
        <ul className="plain counts">
          {evidence.checks.map((check) => (
            <li key={check.name}>
              <span>{checkName(check.name)}</span>
              <span>
                {checkResult(check)}
                {!check.ok && ' (failed)'}
              </span>
            </li>
          ))}
        </ul>
      </details>
      <details className="entry">
        <summary>What changed in the file</summary>
        <p className="lab">Old first line</p>
        <pre className="raw">{evidence.oldHeader}</pre>
        <p className="lab">New first line</p>
        <pre className="raw">{evidence.newHeader}</pre>
        <p className="lab">
          Columns are now separated by {SEPARATORS[evidence.separator] ?? evidence.separator}. Dates are written like{' '}
          {DATES[evidence.dateFormat] ?? evidence.dateFormat}.
        </p>
        <ul className="plain counts">
          {evidence.columns.map((column) => (
            <li key={column.field}>
              <span>{FIELDS[column.field] ?? column.field}</span>
              <span className="typed">
                column {column.column}, headed &ldquo;{column.heading}&rdquo;
              </span>
            </li>
          ))}
        </ul>
      </details>
    </>
  );
}

interface FailedProps {
  jobs: Reloadable<FailedJobList>;
  dead: Reloadable<DeadUpdate[]>;
  blocked: boolean;
  onRetryRun: (id: string) => void;
  onRetryDelivery: (update: DeadUpdate) => void;
}

export function FailedJobs({ jobs, dead, blocked, onRetryRun, onRetryDelivery }: FailedProps) {
  const unchecked = jobs.value?.unchecked ?? [];
  const allChecked = !jobs.failed && !dead.failed && jobs.value !== null && dead.value !== null && unchecked.length === 0;
  const cut = new Set(
    jobs.value?.runs
      .map((run) => run.workflowName)
      .filter((name, _, all) => all.filter((other) => other === name).length >= FAILED_LIMIT),
  );

  return (
    <>
      <h3>Failed jobs</h3>
      {jobs.failed && <p role="alert">Failed jobs could not be checked. This is not an all clear.</p>}
      {dead.failed && (
        <p role="alert">Failed updates between parts of the app could not be checked. This is not an all clear.</p>
      )}
      {unchecked.map((workflow) => (
        <p key={workflow} role="alert">
          The {jobName(workflow)} could not be checked. This is not an all clear.
        </p>
      ))}
      {!jobs.failed && !dead.failed && (jobs.value === null || dead.value === null) && (
        <p className="lab" role="status">
          Checking&hellip;
        </p>
      )}
      {allChecked && jobs.value!.runs.length === 0 && dead.value!.length === 0 && <p>Nothing has failed.</p>}
      {jobs.value?.runs.map((run) => (
        <div key={run.id}>
          <div className="job">
            <span>{capital(jobName(run.workflowName))}</span>
            <span className="lab">failed {day(run.finishedAt ?? run.createdAt)}</span>
            <button type="button" className="act" disabled={blocked} onClick={() => onRetryRun(run.id)}>
              Try again
            </button>
          </div>
          {run.workflowName === DAILY_DOWNLOAD && (
            <p className="lab">
              If the downloaded file itself was bad, &ldquo;Try again&rdquo; only reads the same saved file again. Use
              &ldquo;Run now&rdquo; below to download a fresh one.
            </p>
          )}
          <RunError runId={run.id} />
        </div>
      ))}
      {[...cut].map((workflow) => (
        <p key={workflow} className="lab">
          Only the newest {FAILED_LIMIT} failures of the {jobName(workflow)} are shown.
        </p>
      ))}
      {dead.value?.map((update) => (
        <div key={`${update.eventId} ${update.consumer}`}>
          <div className="job">
            <span>An update between parts of the app</span>
            <span className="lab">failed {day(update.failedAt)}</span>
            <button type="button" className="act" disabled={blocked} onClick={() => onRetryDelivery(update)}>
              Try again
            </button>
          </div>
          <details className="entry">
            <summary>What went wrong</summary>
            <p>{plainError(update.lastError)}</p>
          </details>
        </div>
      ))}
    </>
  );
}

/** The error is only asked for once the owner opens it. */
function RunError({ runId }: { runId: string }) {
  const [open, setOpen] = useState(false);
  return (
    <details className="entry" onToggle={(event) => event.currentTarget.open && setOpen(true)}>
      <summary>What went wrong</summary>
      {open && <RunErrorText runId={runId} />}
    </details>
  );
}

function RunErrorText({ runId }: { runId: string }) {
  const loaded = useLoad(runId, (signal) => whatWentWrong(runId, signal));
  if (loaded.state !== 'done') {
    return <p className="lab">{loaded.state === 'failed' ? 'This could not be loaded.' : 'Loading\u2026'}</p>;
  }
  return <p>{plainError(loaded.value)}</p>;
}

function Recent() {
  const recent = useReloadable(loadRecent);
  return (
    <Loaded from={recent}>
      {(runs) => (
        <ul className="plain counts">
          {runs.map((run) => (
            <li key={run.id}>
              <span>{capital(jobName(run.workflowName))}</span>
              <span>
                {day(run.createdAt)}, {STATUS[run.status]}
              </span>
            </li>
          ))}
          {runs.length === 0 && <li>No job has run yet.</li>}
        </ul>
      )}
    </Loaded>
  );
}

function Past({ from }: { from: Reloadable<Repair[]> }) {
  return (
    <Loaded from={from}>
      {(repairs) => {
        const past = repairs.filter((repair) => repair.status !== 'PROPOSED');
        return (
          <ul className="plain">
            {past.map((repair) => (
              <li key={repair.id}>
                {day(repair.decidedAt ?? repair.createdAt)} &middot; {capital(jobName(repair.workflowName))} &middot;{' '}
                {pastLine(repair)}
              </li>
            ))}
            {past.length === 0 && <li>No repairs yet.</li>}
          </ul>
        );
      }}
    </Loaded>
  );
}
