# 0002: Workflow engine and fund NAV collection

Status: approved

## Context
Phase 0 built the skeleton: module packages with boundary tests, six schemas, login,
health and trace IDs. There is no engine code. RFC 0001 outlined the engine's
contracts, states and tables. This RFC fills them in and adds the first workflow,
which collects mutual fund NAVs.

**Latest-NAV file**, checked on 2026-12-23 by downloading
`https://www.amfiindia.com/spages/NAVAll.txt`, which redirects to
`portal.amfiindia.com`:

- about 1.5 MB of semicolon-separated text with 8 columns: `Scheme Code;ISIN Div
  Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset
  Value;Date`, dates as `dd-MMM-yyyy`, `-` for a missing ISIN
- blank lines and heading lines (category, fund house) between data rows
- 14,546 data rows, of which 8,870 were dated 22-Dec-2026; the rest are older, some
  from 2018

The file holds only the latest NAV per scheme, so it cannot supply a missed day.

**Terms of use**, checked on 2026-12-23. `https://www.amfiindia.com/terms-of-use`
permits access for personal and non-commercial use, but also says that site users
shall not store electronically any significant portion of the site, and may not
publish or redistribute content. It says nothing explicit about automated clients.
`robots.txt` disallows only `/admin/`, `/login/` and `/search/`. Permission for an
automated job that stores NAVs is therefore **not clear**, and none has been
obtained. Told this, the owner decided on 2026-12-23 to switch the automatic daily
run on and **accepts the risk**. `schedule-enabled` defaults to true once the
scheduled workflow is built; setting it to false stops the automatic run, and the
source is kept replaceable.

**History download**, checked on 2026-12-23 with one 3-day request: it works (see
"History source").

**Unverified:** the history download's maximum date range, and its answer to an
empty range or a future end date; the latest file's text encoding and whether its
NAV fields ever hold non-numbers.

## Goals
- A workflow collects NAVs by itself once a day, when the application is first
  running and online that day
- Killing the process mid-run loses nothing and stores nothing twice
- No NAV day is lost when the laptop was off (depends on the history source)
- The owner can list runs, see why one failed, start one and retry one
- The carry-over items from phase 0 are closed

## Non-goals
- AI calls, AI repair, the website, alerts
- Outbox relay and event consumers (phase 2)
- Compensation, branching, circuit breakers, metrics server
- Loading years of past NAVs (planned in phase 2); scheme categories and fund
  houses; returns
- Accepting held rows (phase 2; phase 1 only shows them)
- Cron schedules
- Docker, a new service, a second instance in production use

## Design

### Shape
Everything runs in the one application (ADR 0010).

```
scheduler ──creates──> engine.workflow_run + first engine.step_run
worker ──claims step──> handler (no database writes) ──> completion transaction:
         step result + module writes + outbox + next step
recovery ──expired lease──> step READY again, or DEAD
```

`engine` holds all of the machinery. `marketdata` publishes one workflow definition
and owns the NAV tables. `web` exposes both through their `api` packages.

### Engine contracts
The types in RFC 0001 ("Engine registration", "Events") are adopted, except that
`Schedule` changes (ADR 0015). It no longer holds a cron expression:

```java
/** At most one run per calendar day in this zone, started once the check passes. */
public record Schedule(ZoneId zone, ReadinessCheck readiness) {}

@FunctionalInterface
public interface ReadinessCheck { boolean isReady(); }  // quick; false means try later

/** The step could not run for an outside reason. It waits, and no attempt is used. */
public class StepDeferredException extends RuntimeException {
    public StepDeferredException(String reason, Duration delay);
}
```

One interface and its records are added for reading and retrying runs:

```java
public interface EngineRuns {
    List<WorkflowSummary> workflows();
    List<RunSummary> runs(RunQuery query);      // newest first
    Optional<RunDetail> run(UUID runId);
    void retry(UUID runId);  // RunNotFoundException, RunNotFailedException
}

public record WorkflowSummary(String name, int version, Optional<ZoneId> dailyZone,
        Optional<LocalDate> lastScheduledDate) {}
public record RunQuery(Optional<String> workflow, Optional<RunStatus> status, int limit) {} // limit 1..200
public record RunSummary(UUID id, String workflowName, int workflowVersion, String runKey,
        RunStatus status, String traceId, Instant createdAt, Instant finishedAt) {}
public record RunDetail(RunSummary run, List<StepView> steps) {}
public record StepView(String name, int seq, StepStatus status, int attempt, Instant availableAt,
        String lastError, String outputJson, List<AttemptView> attempts) {}
public record AttemptView(int attempt, String workerId, Instant startedAt, Instant finishedAt,
        String outcome, String error) {}
```

`WorkflowLauncher.start` throws `UnknownWorkflowException` for an unregistered name.

### Engine tables
`V1__engine.sql`. Times are `timestamptz`, JSON is kept as `text`, exactly as given.

| Table | Columns | Keys |
|---|---|---|
| `workflow_run` | id uuid, workflow_name, workflow_version, run_key, status, input, trace_id, created_at, finished_at | pk id; unique (workflow_name, run_key) |
| `step_run` | id uuid, run_id, step_name, seq, status, attempt, available_at, lease_owner, lease_token uuid, lease_expires_at, input, output, last_error, created_at, finished_at | pk id; unique (run_id, step_name); index (status, available_at) |
| `step_attempt` | step_run_id, lease_token, attempt, worker_id, started_at, finished_at, outcome, error | pk lease_token |
| `outbox` | id uuid, event_type, event_version, aggregate_id, payload, trace_id, occurred_at, available_at, attempts, published_at, dead_at | pk id |

RFC 0001's `schedule` table is dropped: the unique run key records which days have
run. `processed_event` is left to phase 2, with the relay that uses it. Run and step
states are those of RFC 0001. Attempt outcomes: `SUCCEEDED`, `FAILED`, `TIMED_OUT`,
`LEASE_EXPIRED`. Stored errors are cut to 2,000 characters. All times come from the
injected `Clock`, not the database's `now()`.

### Execution
ADR 0008 applies. In detail:

- **Claim.** One short transaction picks the oldest due `READY` step with
  `FOR UPDATE SKIP LOCKED`, sets the lease, adds one to `attempt` and inserts the
  attempt row.
- **Run.** The handler runs on its own virtual thread, under the run's trace ID. The
  worker waits up to the step timeout, then interrupts it and records `TIMED_OUT`. A
  thread that ignores the interrupt is abandoned: it cannot write to the database.
- **Heartbeat.** Extends the lease while the worker waits, and only while the token
  still matches. It stops before completion.
- **Complete.** In one transaction, first update the step where it is `RUNNING` with
  the same token. No row means roll back and apply nothing. The update locks the row,
  so recovery cannot take it while `writes`, the outbox insert and the next step run.
- **Fail.** Same token check. `PermanentStepException` or no attempts left gives
  `DEAD` and a `FAILED` run. Otherwise `READY` after
  `min(initialBackoff * multiplier^(attempt-1), maxBackoff)`. An exception from
  `writes` rolls back completion and is then recorded this way.
- **Defer.** Same token check. `StepDeferredException` returns the step to `READY`
  after its delay, gives the attempt back, removes the attempt row and keeps the
  reason in `last_error`. The run stays `RUNNING`, however long this repeats.
- **Recovery.** Every few seconds, `RUNNING` steps with an expired lease (again
  `SKIP LOCKED`) go to `READY` or `DEAD`. A crash therefore uses up one attempt.
- **Missing definition.** A step whose workflow version is not registered goes `DEAD`.
- **Retry by the owner.** Only on a `FAILED` run: the dead step returns to `READY`
  with `attempt` 0, the run to `RUNNING`.
- **Shutdown.** Stop claiming, wait up to 25 seconds, interrupt the rest. Lease
  expiry recovers them.

### Scheduling
There is no fixed time of day. A scheduled workflow runs once per calendar day, the
first time that day that the application is running and online (ADR 0015).

The scheduler ticks at startup and then every `scheduler.tick`. For each scheduled
definition:

1. `today` is the date of the injected `Clock` in the schedule's zone.
2. If a run with `run_key` = `daily:<today>` exists, do nothing. The check is not
   called.
3. If `readiness.isReady()` is false, do nothing. No run, step or attempt is created,
   so being offline is never a failure.
4. Otherwise `WorkflowLauncher.start(name, "daily:<today>", "{}")`, which creates at
   most one run for that key.

This one rule covers startup, a connection that appears later, a date change while
running and waking from sleep, each within one tick. Days on which the application
never ran or was never online get no run; history catch-up covers their NAVs. A
daily run that fails is not repeated that day; the owner can retry it. A manual run
does not count as the day's run. Scheduled runs get a new trace ID; manual runs take
the request's.

**Online check.** `marketdata` supplies the `ReadinessCheck`: a TCP connection to
the host and port of the source, with a 5 second timeout, sending and downloading
nothing. It also reads as offline when that site is down.

**Connection lost during a run.** When a download fails, the fetch step runs the same
check. If it fails too, the step throws `StepDeferredException` with a 5 minute
delay; otherwise the failure uses an attempt as usual. This applies to manual runs
as well.

### Settings
Records annotated `@ConfigurationProperties` and `@Validated`; needs
`spring-boot-starter-validation`. A bad value stops startup.

| Property | Default | Rule |
|---|---|---|
| `finance.engine.scheduler.enabled` | true | |
| `finance.engine.scheduler.tick` | 30s | positive |
| `finance.engine.workers.enabled` | true | |
| `finance.engine.workers.count` | 2 | 1 to 8 |
| `finance.engine.workers.poll` | 1s | positive |
| `finance.engine.lease.duration` | 30s | positive |
| `finance.engine.lease.heartbeat` | 10s | at most half the duration |
| `finance.engine.recovery-interval` | 10s | positive |

Tests get `src/test/resources/config/application.yml`, which switches scheduler and
workers off. It outranks the main file and test properties can still turn them on.
Engine tests call one tick, one claim-and-run or one recovery pass directly.

### Database timeouts
On the datasource: pool size 5, connection wait 5s, `connectTimeout` 5s,
`socketTimeout` 30s, `statement_timeout` 20s, `lock_timeout` 10s,
`idle_in_transaction_session_timeout` 30s. Flyway uses the same settings.

### Trace ID
`TraceContext` gains `Optional<String> currentId()`, `String newId()` and
`<T> T callWith(String traceId, Callable<T> block) throws Exception`.

### NAV workflow
`marketdata.nav-collection`, version 1, `aiRepairAllowed` true (public data only).

| Step | Does | Output |
|---|---|---|
| `fetch-latest` | downloads the latest file and stores it (ADR 0013) | file sha256, path |
| `load-latest` | parses, checks, stores NAVs and schemes | counts (see "Load counts") |
| `fetch-history` | downloads the range worked out from coverage | file sha256, path, from, to |
| `load-history` | parses, checks, stores, moves coverage forward | counts |

The latest NAVs are stored first, so a history failure does not hold them back.
With `history-enabled=false` the last two steps succeed and do nothing. Fetch steps
allow 5 attempts, starting 5 minutes apart, factor 3, at most 2 hours; load steps 3
attempts, starting 1 minute apart. Timeouts: 3 minutes per step.

**Coverage and catch-up (ADR 0011).** `covered_through` is the last date for which a
history range was loaded. The range is:

```
from = covered_through - 7 days   (first ever run: today - 7)
to   = the earlier of today and from + 30 days
```

with "today" in Asia/Kolkata. A successful load sets `covered_through` to the later
of its old value and `to`. After any gap, the next runs continue from where coverage
stopped, about three weeks of backlog per run; the owner can start more runs. The
7-day overlap picks up NAVs published late, which the latest file may overwrite
before we see them.

**History source**, checked on 2026-12-23:
`https://portal.amfiindia.com/DownloadNAVHistoryReport_Po.aspx?frmdt=21-Dec-2026&todt=23-Dec-2026`

- status 200 without a redirect; `text/plain`, UTF-8 without a byte order mark,
  CRLF line ends
- header `Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;ISIN Div
  Reinvestment;Net Asset Value;Date`: the column order differs from the latest file,
  which also has a space after `/`
- dates as `dd-MMM-yyyy`; empty, category and fund-house lines between data rows
- a missing ISIN is usually empty, sometimes `-`; a few ISIN fields hold other text
- 1.9 MB and 17,777 data rows for 21 to 23 December
- no non-numeric NAVs; 222 rows with a zero NAV
- all 8,891 (scheme, date) pairs shared with the latest file had identical NAVs

The maximum date range is **not confirmed**. A request covers 31 days or less
(estimated at about 20 MB, under the size cap). An empty range and a future end date
were not tried; the workflow never asks for a future date.

**Parsing.** Both layouts accept CRLF and LF line ends. Each has its own exact header
line. An ISIN field that does not have the shape of an ISIN (empty, `-` or other
text) is stored as missing and does not hold the row. Zero NAVs have their own rule
(see "Zero NAVs").

**Replaceable source.** Everything specific to the publisher (URLs, download,
both layouts, online check) sits behind one interface in `marketdata`, which returns
a stored file and then parsed NAV rows. Coverage, checks, storage and the workflow
do not depend on it, so another source means a new implementation and new settings.

**Download rules.** JDK `HttpClient`, following redirects but never from HTTPS to
HTTP; 10s connect timeout; a deadline over the whole response; size cap 60 MB; only
status 200. One request at a time, at most two per run. URLs are settings, and tests
use a local server, never the real sites.

**Checks.** The whole file is rejected (`PermanentStepException`) if the header line
is not the expected one, if the latest file has fewer than 10,000 data rows, a
history file none, or if more than 5 percent of data rows are held. A data row is a
line with semicolons; blank and heading lines are skipped. A row is held if its field
count is wrong, the scheme code is not an integer, the NAV is not a decimal of zero
or more (zero is covered under "Zero NAVs"),
the date does not parse or is after today, or the stored NAV for that scheme and date
differs. A held row never changes stored data (ADR 0012). Values are compared as
numbers, so `10.5` equals `10.5000`. Both thresholds are settings.

**Conflicting prices** (decided by the owner). A key is a scheme and date. A key with
no stored NAV is **blocked** when the file being loaded gives two or more different
real prices for it (compared as numbers), or when `nav_held` already records a
conflict for it.

- Every row for a blocked key is held, repeats and zero rows included, and no price
  is stored. This applies to later files too, even one that gives a single price. The
  day has no price until the owner decides (accepting held rows comes in phase 2).
- A stored NAV is never overwritten: rows that differ from it are held.

Identical repeats with no differing price are stored once. The order of lines makes
no difference to what is stored or held. The order of files matters in one case: a
price stored before a conflicting file was seen stays stored.

All rows held for a blocked key have the reason `conflicting prices for this scheme
and date`, whichever file they come from, so loading a file again adds no duplicate.
This reason comes before the zero rules below. Only these rows fill
`nav_held.scheme_code` and `nav_date`; that is what records the conflict. They count
towards the 5 percent limit. So that two overlapping loads cannot slip a price past
a block, `writes` first locks `nav_held` against other writers (`EXCLUSIVE` mode),
then fails if a key it is about to insert has become blocked; the step's retry then
holds it.

**Zero NAVs** (decided by the owner). This applies to a row that passes the other
checks and whose NAV equals zero (`0`, `0.0000`). A *real price* is a NAV above zero.
"Earlier" means an earlier **NAV date**, never earlier in a file or loaded earlier.

| The scheme, for a zero row dated `d` | Result |
|---|---|
| has a real price dated before `d`, stored or anywhere in the same file | held for review |
| has a stored real price for `d` itself (the stored NAV differs) | held for review |
| otherwise | skipped and counted: no held row, nothing else changes |

Skipped rows do not count towards the 5 percent limit. The order of rows within a
file makes no difference. Across files, a zero can be skipped because the earlier
price had not been loaded yet. It is not lost: the raw file is kept, and loading it
again holds the row. The 7-day overlap and the daily latest file repeat this for
recent rows by themselves; phase 2, which loads past NAVs, must reload the stored
files afterwards.

**Load counts.** Each load step's output is `{"inserted", "held", "skippedZero"}`.
The handler works these out by reading stored data; `writes` applies the changes.
The output is saved in `step_run.output` and shown by `GET /api/v1/runs/{runId}`.
Counts are per load, so a row repeated by the overlap is counted again.

**Tables**, in `marketdata`:

| Table | Columns | Keys |
|---|---|---|
| `nav_file` | sha256, source (`LATEST`, `HISTORY`), url, path, size_bytes, fetched_at | pk sha256 |
| `nav_scheme` | scheme_code int, isin_growth, isin_reinvestment, name, plan, option_name, latest_nav_date | pk scheme_code |
| `nav` | scheme_code, nav_date, nav `numeric`, file_sha256, line_number | pk (scheme_code, nav_date) |
| `nav_held` | id, file_sha256, line_number, raw_line, reason, held_at, scheme_code, nav_date | unique (reason, raw_line) |
| `nav_coverage` | id (always 1), covered_through date | pk id |

`nav` references `nav_scheme` and `nav_file`. Each NAV keeps its source file and
line. Scheme details are replaced only by a row at least as new as
`latest_nav_date`; history rows add missing schemes and never change existing ones.
Loads write in key order, in batches of 5,000, in the completion transaction.

`V1__nav.sql` is committed and does not change. `V2` adds:

- to `nav_held`, nullable `scheme_code` and `nav_date`, with an index on the pair
  where it is filled. Existing rows keep both empty: the conflict reason did not
  exist when they were written, so none of them records a conflict
- on `nav`, checks `nav > 0` and `nav <> 'NaN'` (PostgreSQL orders `NaN` above
  zero, so the first check alone lets it through)
- on `nav_held.file_sha256`, a foreign key to `nav_file`

**Event** `marketdata.nav-updated`, version 1, aggregate ID = file sha256, written
by each load step that added rows:

```json
{"source": "LATEST", "fileSha256": "…", "fromDate": "2026-12-22",
 "toDate": "2026-12-22", "inserted": 8870, "held": 0}
```

**Marketdata settings**, validated, under `finance.marketdata.nav`: `latest-url`,
`history-url`, `history-enabled` (true), `schedule-enabled` (true; false is the off
switch for the automatic run), `zone` (Asia/Kolkata),
`cache-dir` (`data/nav`, ignored by Git), `max-bytes`, `min-rows`,
`max-held-percent`, `overlap-days`, `max-range-days`.

`marketdata.api` gains a read-only `NavStatus` interface with `summary()` and
`held(int limit)`.

### HTTP interface, version 1
All need the login. Controllers are in `web` and use DTOs.

| Request | Result |
|---|---|
| `GET /api/v1/workflows` | name, version, daily zone, last scheduled date |
| `POST /api/v1/workflows/{name}/runs` | 202 `{"runId"}`; optional body `{"runKey"}` (`[A-Za-z0-9-]{1,64}`), so a repeat returns the same run; 404 unknown name |
| `GET /api/v1/runs?workflow=&status=&limit=50` | run summaries |
| `GET /api/v1/runs/{runId}` | run, steps with their outputs, attempts, errors; 404 |
| `POST /api/v1/runs/{runId}/retry` | 202; 404; 409 if not `FAILED` |
| `GET /api/v1/marketdata/navs/summary` | `coveredThrough`, `latestNavDate`, `schemes`, `navRows`, `heldRows` |
| `GET /api/v1/marketdata/navs/held?limit=50` | held rows with reason, file and line |

The stored run key is `manual:<runKey>`, random when none is given. Errors are
`application/problem+json`. Paths carry only workflow names and run IDs, because
paths are logged; private values never go in a path (ADR 0014).

Reading works in a browser. For the two `POST`s, `scripts/engine.ps1` asks for the
password (it does not read `.env`), fetches the CSRF cookie with a `GET` and sends it
back in the header.

## Alternatives
- **Separate worker process or service:** survives a web crash, but costs memory and
  setup for one user.
- **One step doing download and load:** fewer files, but a parse fault would repeat
  the download and leave no saved input to replay.
- **Raw files in the database:** one place to back up, but grows the database and
  pushes large values through step data.
- **History report as the only source:** one parser, but every run would depend on
  the larger request, whose limits are not fully known.
- **A third-party NAV API for gaps:** one request per scheme, thousands per gap, and
  another party's terms. Kept as a fallback to decide on.
- **A fixed time of day:** the laptop may be off then.
- **Run every missed day:** does not help, since each would fetch the same file.
- **Operating system task scheduler:** can start a program at logon, but is set up
  outside the application and does not remember what has run.
- **Watch network events:** platform-specific; a check on each tick is enough.
- **Overwrite a NAV when the source changes it:** follows corrections automatically,
  but a bad file could damage good data.

## Trade-offs
- At most `workers.count` steps run at once; enough for this load.
- An abandoned thread can hold memory until it ends.
- Gap-free history rests on one publisher report, checked with a single short
  request.
- A genuine correction by the publisher waits in `nav_held`.
- Implausible day-to-day jumps were not checked at first; see the amendment below.
- Outbox rows accumulate until phase 2.
- The time of the daily download varies. NAVs published after it arrive with a later
  day's history download.

## Failure modes

| Failure | Result |
|---|---|
| Process killed during a handler | lease expires, step runs again |
| Process killed inside completion | transaction rolls back, step runs again |
| Slow worker after losing its lease | token mismatch, nothing applied |
| Database down | loops log, back off and resume |
| Site down or slow | retries with backoff, then `DEAD`; the next run covers the gap |
| Format changed or error page served | file rejected, run `FAILED`, stored data unchanged |
| Cached file missing at load | step `DEAD`; start a new run |
| Laptop off or asleep | today's run at next start or wake; history fills the days |
| Offline | no run is created; it starts when the connection appears |
| Connection lost mid-run | fetch step waits, using no attempts |
| Scheduled and manual run overlap | inserts are idempotent; a deadlock is retried |
| Disk full | fetch fails and retries |

## Security
- Every API path needs the login; `POST`s need the CSRF token.
- Inputs are validated: bounded `limit` and `runKey`, parsed UUIDs and enums.
- Downloaded text is untrusted: size-capped, parsed strictly, bound as SQL
  parameters. File names come from the hash, never from the response.
- No secrets or private data in step inputs, errors, events or logs.

## Testing
No test uses the real sites. Fixtures are made-up rows in the real layout.

- Engine: claim by two workers, stale token, backoff and `DEAD`, timeout, heartbeat,
  recovery, retry of a dead step, shutdown, deferral that leaves `attempt` unchanged
- Daily scheduling, with a settable `Clock` and a fake `ReadinessCheck`, calling one
  tick at a time:
  - ready: one run; further ticks and a new scheduler instance (a restart) on the
    same date add none
  - not ready: no rows at all; ready later that day: one run
  - the clock passes 00:00 India time (18:30 UTC): one new run
  - several days not ready, then ready: one run, for today
  - today's run failed: no second run
- Online check against a local socket, open and closed; a fetch step with a failed
  download defers when the fake says offline and uses an attempt when it says online
- NAV: parsers and each check; loading twice; a changed value is held; conflicting
  prices are all held, in either line order, and block the key for later files; the
  `V2` constraints; coverage and range arithmetic with a fixed `Clock`
- **Kill tests.** A child JVM runs the application on the test classpath with
  `finance.test.reset-schemas=false`, workers on and a short lease, and is destroyed
  forcibly:
  - engine: once while a test handler is running, once while its `writes` are inside
    the completion transaction. The test workflow is registered only by a test main
    class, not by component scanning
  - NAV: once while the local server stalls a download, once while the load is
    blocked by a table lock the parent holds
  - after a restart: the run is `SUCCEEDED`, rows equal the fixture exactly, one
    outbox event per load, and the interrupted step has two attempts

## Rollout
Tasks 1.1 to 1.15 in `docs/plan.md`, in order, each committed after review. New
migrations only add tables, nullable columns, indexes and constraints. The schedule is on by default once task 1.14 is done, so
the next start of the application while online downloads from the publisher. To
stop it, set `finance.marketdata.nav.schedule-enabled=false` (for example in
`.env`). The phase is accepted when a real scheduled run has succeeded, a few NAVs
match the publisher's site and the kill tests pass.

## Open questions
Decided by the owner on 2026-12-23:

- The NAV workflow runs on the first occasion each day that the application is
  running and online, not at a fixed time.
- The automatic daily run is on, although the publisher's terms do not clearly allow
  it (see Context). This is a risk the owner accepts, not a permission.
- Loading past years of NAVs is planned in phase 2.
- Phase 1 shows held values; accepting them comes in phase 2.
- If the history download cannot be used, what to do is decided then. It was checked
  and works (see "History source").

None open.

## Amendment: price jumps are held
Recorded 2027-01-02. A new price that moves too far is held with the reason `price
moved too far from the earlier price` and not stored.

- The limit is `finance.marketdata.nav.max-jump-percent` (25, at least 1), up or
  down, and twice that when the two prices are more than 7 days apart. A move of 0.01
  or less is never held.
- Prices more than `finance.marketdata.nav.jump-max-gap-days` (30) apart are not
  compared. The distance is measured from the fund's nearest price on that side,
  held jumps included, so a new level repeated day after day does not pass by itself.
- Each price is compared with the last accepted one, stored or in the same file.
  Older history is loaded after newer, so where there is no earlier price in reach,
  rows are checked newest first from the later stored price.
- A fund's first price has nothing to be compared with.
- These rows record the fund and date, so a SIP purchase that would need that price
  waits. They count towards the held limit that rejects a file.
- The owner may accept one (this adds to the accept rule of RFC 0003). Later loads
  compare with the accepted price; days outside the daily download need a reload. A
  rejected value is not stored or held again for that fund and date.

The limits are a judgement, not measured against real data. A real move larger than
the limit, such as a unit split, waits for the owner.
