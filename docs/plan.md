# Plan

Each phase starts with an RFC, which breaks it into tasks, and ends with a report
and the owner's approval.

| Phase | Result | Acceptance criteria | Status |
|---|---|---|---|
| 0 | Skeleton and first RFC | `mvn verify` passes, the app starts healthy on the local PostgreSQL, module boundary test exists, RFC 0001 approved | Done |
| 1 | Engine collecting fund NAVs | Scheduled NAV workflow runs; killing a worker mid-run loses and duplicates nothing | RFC 0002 approved, in progress |
| 2 | SIP tracking and first graphs | Value and XIRR match a hand-worked example; NAV and SIP graphs shown | Not started |
| 3 | Stock data, scoring, shortlists | About 50 companies loaded; scores match hand-worked examples; shortlist saved | Not started |
| 4 | AI filing reader | Accuracy measured against XBRL; every figure links to its page | Not started |
| 5 | AI repair, Ask, alerts | Injected failures scored (fixed out of total); answers cite sources | Not started |

Phase 2 also plans loading past years of NAVs (then reloading the stored files, so
that zero NAVs are judged again) and accepting held NAV rows.

## Current tasks
Phase 1, from [RFC 0002](rfcs/0002-engine-and-nav-collection.md), approved. Do them
in order; shared files (`pom.xml`,
`application.yml`, test support) have one task at a time.

Java paths are under `src/main/java/com/financeengine/` (main) or
`src/test/java/com/financeengine/` (test). Every task ends with `mvn verify` passing
and its output shown. No test contacts a real site.

### 1.1 Close the test connection gap. Status: Done
Owns: test `architecture/TestConnectionRule*`, test
`architecture/connectionfixture/**`.

- outside `support`, test code using `DriverManagerDataSource`, `HikariDataSource`,
  `PGSimpleDataSource` (or another PostgreSQL data source or the driver itself), or
  giving Flyway its own URL, fails the rule
- each case has a fixture shown to fail; existing tests still pass

### 1.2 Wider schema scan. Status: Done
Owns: test `architecture/SchemaScan*`, `src/test/java/com/archfixture/schemascan/**`.

- reports another module's schema in a comma join, in `nextval`, `currval` and
  `setval` with a quoted name, and in a `::regclass` cast
- one fixture per case; own-schema forms and ordinary comments are not reported

### 1.3 Trace context and database timeouts. Status: Done
Owns: main `platform/trace/**`, test `platform/trace/**`, test `platform/db/**`,
`src/main/resources/application.yml`.

- `currentId`, `newId` and `callWith` exist as in the RFC; `callWith` restores the
  previous ID after an exception, including a checked one
- the pool size and the six timeouts in the RFC are set; a test shows a statement
  over a lowered `statement_timeout` is cancelled, and reads the settings back from
  a live connection

### 1.4 Engine contracts and tables. Status: Done
Owns: main `engine/api/**`, main `engine/internal/registry/**`, test `engine/**`,
`src/main/resources/db/migration/engine/**`.

- the types of RFC 0001 and RFC 0002 are in `engine.api`
- `V1__engine.sql` creates the four tables with their keys
- startup rejects duplicate (name, version), an empty step list, duplicate step
  names and two scheduled versions of one name, each with a test

### 1.5 Start, claim, complete and fail. Status: Done
Owns: main `engine/internal/run/**`, test `engine/internal/run/**`.

- `WorkflowLauncher` returns the same run for the same name and key
- one call claims and runs one step; two concurrent claims never get the same step
- completion applies `writes`, events and the next step together, or nothing
- tests cover a stale token, failing `writes`, backoff times with a fixed `Clock`,
  `PermanentStepException`, attempts used up and a missing version
- a `StepDeferredException`, however often repeated, waits its delay, uses no attempt
  and leaves the run `RUNNING`
- step code and logs carry the run's trace ID

### 1.6 Worker loop, leases and settings. Status: Not started
Owns: `pom.xml`, main and test `engine/internal/run/**` and `engine/internal/registry/**`, main `engine/internal/worker/**`, `engine/internal/config/**`, test
`engine/internal/worker/**`, `src/main/resources/application.yml`,
`src/test/resources/config/application.yml`.

- engine settings are validated `@ConfigurationProperties`; a bad value stops
  startup naming the property
- heartbeat, step timeout, lease recovery and graceful shutdown work as in the RFC,
  each tested
- in tests, scheduler and workers are off unless a test turns them on, with a test
  showing no step is claimed by default

### 1.7 Daily scheduler. Status: Not started
Owns: main `engine/internal/schedule/**`, test `engine/internal/schedule/**`.

With a settable `Clock` and a fake `ReadinessCheck`, one tick at a time:

- ready: one run keyed `daily:<date>`; more ticks and a new scheduler instance on the
  same date add none, and the check is not called again
- not ready: no run, step or attempt row; ready later that day: one run
- crossing 00:00 India time: one new run; several days not ready: one run, for today
- a failed daily run is not repeated that day; a manual run does not count as it
- a tick happens at startup

### 1.8 Run queries and retry. Status: Not started
Owns: main `engine/internal/query/**`, test `engine/internal/query/**`.

- `EngineRuns` is implemented with the filters and limit
- retry works only on a `FAILED` run, resumes from the dead step and resets attempts

### 1.9 Engine API and script. Status: Not started
Owns: main `web/internal/engine/**`, test `web/**`, `scripts/engine.ps1`.

- the five workflow and run endpoints behave as in the RFC, including 202, 404, 409,
  invalid input and problem responses
- 401 without login; `POST` without a CSRF token gets 403
- the script lists runs, starts one and retries one against a running application,
  with output shown; it takes the password at a prompt and prints no secret
- paths hold only workflow names and run IDs

### 1.10 Engine kill test. Status: Not started
Owns: test `support/**`, test `engine/killtest/**`.

- the child process uses the test classpath and `finance.test.reset-schemas=false`,
  and shows it connected to `finance_engine_test`
- killed during a handler, and inside the completion transaction: after restart the
  run succeeds, the step has two attempts, its row and event exist exactly once
- passes five times in a row; no child process is left behind

### 1.11 Confirm the history source. Status: Done
Owns: `src/test/resources/marketdata/**`.

- one manual download of each file; report address, columns, header lines, date
  limit, size, encoding, non-numeric NAVs, and whether values match the latest file
  for the same scheme and date
- small made-up fixtures in both layouts; no copied publisher data is committed
- if the history file is unusable, stop and report before 1.12
- afterwards the RFC's "History source" section is updated

### 1.12 NAV tables, parsers and loading. Status: Done
Owns: main `marketdata/internal/nav/store/**` and `.../nav/parse/**`, the same test
paths, `src/main/resources/db/migration/marketdata/**`.

- both layouts parse, with CRLF and with LF line ends; every whole-file and row check
  has a test
- an ISIN field that is not ISIN-shaped is stored as missing
- a zero NAV for a scheme with no real price dated earlier, stored or in the same
  file, is skipped: no `nav` or `nav_held` row, and `skippedZero` counts it
- a zero NAV for a scheme with an earlier-dated real price is held, whether that
  price is already stored or appears before or after it in the same file; a zero for
  a date with a stored real price is held and the price kept
- a zero loaded before an earlier-dated price is skipped; loading the same file again
  after that price is stored holds it
- a real price dated later than the zero does not cause it to be held
- skipped rows do not count towards the held-percentage limit
- each load returns its `inserted`, `held` and `skippedZero` counts
- loading the same file twice with no other load between changes nothing; a differing
  value is held and the
  stored one is kept; money values are `BigDecimal`
- every NAV has its file hash and line number

### 1.12b Hold conflicting prices. Status: Not started
To be done before 1.14. Owns: main `marketdata/internal/nav/store/**` and
`.../nav/parse/**`, the same test paths, and
`src/main/resources/db/migration/marketdata/**`. Rule: RFC 0002, "Conflicting
prices". Each point below has a test:

- two different prices for one scheme and date, none stored: both rows are held and
  no price is stored
- three or more rows for the key, including a repeat or a zero: all are held
- a conflicting file, then a file with a single price for the key: nothing is stored
  and that row is held
- loading either file again adds no duplicate held row
- writes prepared before a conflict was recorded do not store the blocked price
- with the lines in any order, the same prices are stored and the same rows held
- identical repeats with no differing price are stored once; `10.5` and `10.5000`
  are identical
- with a price already stored, it is unchanged and only differing rows are held
- the class comment in `NavSorting` is corrected: it says the order of rows makes no
  difference, but the first of two differing prices was the one stored
- a new `V2` migration adds the `nav_held` columns as in the RFC and `V1__nav.sql`
  is unchanged; rows held before it are kept, with both columns empty
- the database rejects a `nav` of zero, below zero or `NaN`, and a `nav_held` row
  whose file is not in `nav_file`

### 1.13 Download and file storage. Status: Done
Owns: main `marketdata/internal/nav/fetch/**`, test
`marketdata/internal/nav/fetch/**`.

- against a local server: redirect followed, non-200, oversize and stalled
  responses fail
- files are written atomically, compressed, named by hash
- everything specific to the publisher sits behind one interface, so the source can
  be replaced
- the online check is true for an open local socket, false for a closed one, and
  sends and downloads nothing

### 1.14 NAV workflow, status API and NAV kill test. Status: Not started
Owns: main `marketdata/api/**`, `marketdata/internal/nav/workflow/**`,
`web/internal/marketdata/**`, the same test paths, test `marketdata/killtest/**`,
`src/main/resources/application.yml`.

- the four-step workflow, coverage arithmetic and event are as in the RFC
- the load steps' outputs carry the three load counts, visible in the run's detail
- the schedule flag defaults to true (owner's accepted risk, RFC 0002); against a
  local server the day's run starts, and with the flag false none does
- tests never reach the publisher: the scheduler stays off or the source points to a
  local server
- a failed download while the fake check says offline defers the step; while it says
  online it uses an attempt
- after a simulated gap longer than 31 days, successive runs leave no date out
- summary and held endpoints need the login
- killed during a download and during a load: after restart the NAV rows equal the
  fixtures exactly, with one event per load
- uses the 1.10 child-process support without changing it

### 1.15 First real run (owner). Status: Not started
The publisher's terms do not clearly allow an automated job that stores NAVs, and no
permission has been obtained. The owner accepts this risk and has the schedule on
(RFC 0002, "Context"); `schedule-enabled=false` switches it off.

- one scheduled run succeeds; a few NAVs match the publisher's site

## Phase 0 tasks
Phase 0, from RFC 0001, approved. Do them in order:
each depends on the one before, and `pom.xml` and `application.yml` have one owner
at a time. Phase 0 does not use Docker (ADR 0009).

Before 0.3, the owner creates the role and both databases (SQL in the RFC) and
fills `.env` with `DB_PASSWORD` and `APP_PASSWORD`.

Java paths below are under `src/main/java/com/financeengine/` (main) or
`src/test/java/com/financeengine/` (test).

### 0.1 Maven build and entry point. Status: Done
Owns: `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/**`, `.gitattributes`,
main `FinanceEngineApplication.java`, main `platform/time/**`,
test `platform/time/**`, `src/main/resources/application.yml`.

- `pom.xml` declares all phase 0 dependencies from the RFC, with Java 21 and
  Surefire (`*Test`) and Failsafe (`*IT`)
- versions verified against current releases and listed in the report
- a UTC `Clock` bean exists, with a unit test
- `./mvnw verify` passes with output shown

### 0.2 Module packages and boundary tests. Status: Done
Owns: main `{engine,marketdata,filings,research,portfolio,ai,web,platform}/**/package-info.java`,
test `architecture/**`, `src/test/java/com/archfixture/**`.

- `api` and `internal` packages exist as the RFC describes
- the six ArchUnit rules and the schema scan are implemented
- each rule and the scan are shown to fail on a deliberately wrong fixture
- `mvn test` passes without a database

### 0.3 Database and migrations. Status: Done
Owns: main `platform/db/**`, test `platform/db/**`, test `support/**`,
`src/test/resources/**`, `src/main/resources/application.yml`,
`src/main/resources/db/**`, `.env.example`.

- `.env.example` lists `DB_PASSWORD`, `APP_PASSWORD`, `NVIDIA_API_KEY`, all empty
- the app reads `DB_PASSWORD` from `.env`; a blank one stops startup with a message
  naming it
- an `*IT` starts the application on `finance_engine_test` and finds the six
  schemas, each with its own Flyway history table
- test support forces the test database and checks `current_database()` before any
  change, as in the RFC; a test shows the check rejects `finance_engine`
- schemas are dropped once per test run and tables truncated before each database
  test, shown with a scratch table; a second concurrent run fails clearly
- migrating twice against the same database succeeds
- `mvn verify` passes with output shown

### 0.4 Login, health, logging and trace IDs. Status: Done
Owns: main `platform/security/**`, `platform/web/**`, `platform/trace/**` and the
same test paths, `src/main/resources/application.yml`, test `support/**`.

- health, liveness and readiness answer without login and show status only;
  readiness includes the database
- other requests without login get 401; with the password they are accepted;
  a state-changing request without a CSRF token gets 403
- blank `APP_PASSWORD` stops startup with a clear message
- every response has `X-Trace-Id`, matching `traceId` in the log
- graceful shutdown and structured logging are configurable as in the RFC
- `./mvnw spring-boot:run` starts on `finance_engine`, listens on `127.0.0.1` only
  and reports healthy, without `NVIDIA_API_KEY`; output shown
- `mvn verify` passes with output shown

### 0.5 Application container. Status: Deferred
Not part of phase 0 or its acceptance criteria. To be planned again when Docker can
be used on the machine.
