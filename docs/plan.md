# Plan

Each phase starts with an RFC, which breaks it into tasks, and ends with a report
and the owner's approval.

| Phase | Result | Acceptance criteria | Status |
|---|---|---|---|
| 0 | Skeleton and first RFC | `mvn verify` passes, the app starts healthy on the local PostgreSQL, module boundary test exists, RFC 0001 approved | Done |
| 1 | Engine collecting fund NAVs | Scheduled NAV workflow runs; killing a worker mid-run loses and duplicates nothing | Done; accepted 2026-12-23 |
| 2 | SIP tracking and first graphs | Value and XIRR match a hand-worked example; NAV and SIP graphs shown | Code done and reviewed; first backfill and statement check wait for a first SIP |
| 3 | Stock data, scoring, shortlists | About 50 companies loaded; scores match hand-worked examples; shortlist saved | Built; 15 of about 50 companies loaded |
| 4 | Filing reader and AI analysis | Accuracy measured against XBRL; every figure links to its page | Built and reviewed; accuracy not measured (4.10 not done) |
| 5 | AI repair, Ask, alerts | Injected failures scored (fixed out of total); answers cite sources | Built and reviewed; real-model score not run |
| 6 | Suggestions that match your interests | A hint, then actions, change the list; each suggestion shows its path; works with Neo4j stopped | Built; measured by simulation; owner acceptance (6.13) waiting |

Phase 2 also includes loading past NAVs of held funds from the first SIP date (then
reloading the stored files, so that zero NAVs are judged again) and accepting held
NAV rows.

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

### 1.6 Worker loop, leases and settings. Status: Done
Owns: `pom.xml`, main and test `engine/internal/run/**` and `engine/internal/registry/**`, main `engine/internal/worker/**`, `engine/internal/config/**`, test
`engine/internal/worker/**`, `src/main/resources/application.yml`,
`src/test/resources/config/application.yml`.

- engine settings are validated `@ConfigurationProperties`; a bad value stops
  startup naming the property
- heartbeat, step timeout, lease recovery and graceful shutdown work as in the RFC,
  each tested
- in tests, scheduler and workers are off unless a test turns them on, with a test
  showing no step is claimed by default

### 1.7 Daily scheduler. Status: Done
Owns: main `engine/internal/schedule/**`, test `engine/internal/schedule/**`.

With a settable `Clock` and a fake `ReadinessCheck`, one tick at a time:

- ready: one run keyed `daily:<date>`; more ticks and a new scheduler instance on the
  same date add none, and the check is not called again
- not ready: no run, step or attempt row; ready later that day: one run
- crossing 00:00 India time: one new run; several days not ready: one run, for today
- a failed daily run is not repeated that day; a manual run does not count as it
- a tick happens at startup

### 1.8 Run queries and retry. Status: Done
Owns: main `engine/internal/query/**`, test `engine/internal/query/**`.

- `EngineRuns` is implemented with the filters and limit
- retry works only on a `FAILED` run, resumes from the dead step and resets attempts

### 1.9 Engine API and script. Status: Done
Owns: main `web/internal/engine/**`, test `web/**`, `scripts/engine.ps1`.

- the five workflow and run endpoints behave as in the RFC, including 202, 404, 409,
  invalid input and problem responses
- 401 without login; `POST` without a CSRF token gets 403
- the script lists runs, starts one and retries one against a running application,
  with output shown; it takes the password at a prompt and prints no secret
- paths hold only workflow names and run IDs

### 1.10 Engine kill test. Status: Done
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

### 1.12b Hold conflicting prices. Status: Done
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

### 1.14 NAV workflow, status API and NAV kill test. Status: Done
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

### 1.15 First real run (owner). Status: Done
The publisher's terms do not clearly allow an automated job that stores NAVs, and no
permission has been obtained. The owner accepts this risk and has the schedule on
(RFC 0002, "Context"); `schedule-enabled=false` switches it off.

- one scheduled run succeeds; a few NAVs match the publisher's site

## Phase 2 tasks
From [RFC 0003](rfcs/0003-sip-tracking-and-first-graphs.md), approved. Paths and test
rules are as for phase 1; a task that owns a main path owns the same test path. Every
task that changes Java or SQL ends with `mvn verify` passing and its output shown.

**Order and parallel work.**

| Group | Tasks | May run together |
|---|---|---|
| Start | 2.1, 2.3, 2.7, 2.10a, 2.13 | all five |
| Engine | 2.1, then 2.2 and 2.9 | 2.2 with 2.9 |
| NAV data | 2.3, 2.4, 2.5, 2.6, 2.15 | never with each other (shared `marketdata` contracts and migrations) |
| Portfolio | 2.7, 2.8, 2.11 | in this order; 2.8 needs 2.1 and 2.4 |
| Site | 2.10a, then 2.10, 2.12, 2.14 | never with each other (shared `web-ui`); backend tasks do not wait for 2.10a |

`application.yml`, `src/test/resources/config/application.yml`, `pom.xml`,
`.gitignore` and test support have one task at a time. Run only one `mvn verify` or
site build at once (test database lock, RAM). Migrations are numbered in task order.

### 2.1 Event relay. Status: Done
Review: full. Depends: none.
Owns: main `engine/api/**`, `engine/internal/events/**`, `engine/internal/config/**`,
`db/migration/engine/V2__events.sql`, `application.yml`, test
`config/application.yml`.

- `event_delivery`, the `step_attempt` index, `EventPublisher` and the relay are as in
  the RFC; duplicate consumer names stop startup
- two consumers of one event, one failing: the other completes once; the failing one
  backs off by a fixed `Clock` and ends `DEAD`, storing only the exception type
- a handler's write is rolled back when it throws; two relay passes at once deliver
  nothing twice; `publish` outside a transaction fails
- events already in the outbox are delivered; the relay is off in tests by default
- `WorkflowLauncher.start` called from a handler commits or rolls back with it

### 2.2 Dead delivery API. Status: Done
Review: light. Depends: 2.1.
Owns: main `engine/api/**`, `engine/internal/query/**`, `web/internal/events/**`.

- the two dead-delivery requests behave as in the RFC, with 401, 403, 404 and limit
  checks

### 2.3 NAV read interface. Status: Done
Review: light. Depends: none.
Owns: main `marketdata/api/**`, `marketdata/internal/nav/query/**`,
`web/internal/marketdata/**`.

- `NavHistory` without `allotmentNav` and `follow`; the scheme search and NAV series
  requests
- search by name, code and ISIN, with `%` and `_` treated as text; limits enforced;
  decimals are JSON strings; fund codes never in a path

### 2.4 Completeness and allotment NAV. Status: Done
Review: full. Depends: 2.3.
Owns: main `marketdata/api/**`, `marketdata/internal/nav/query/**`,
`marketdata/internal/nav/workflow/**`, `db/migration/marketdata/V3__*.sql`.

- `follow`, `allotmentNav`, `full_from` and the history output's range start are as in
  the RFC
- tests: holiday, before `full_from`, NAV after `covered_through`, gap over the limit,
  conflict in between, followed fund with its own `history_from`
- `V3` against a database holding phase 1 rows keeps them and sets `full_from`

### 2.5 Accept and reject held rows. Status: Done
Review: full. Depends: 2.1, 2.4.
Owns: main `marketdata/api/**`, `marketdata/internal/nav/parse/**`,
`.../nav/store/**`, `.../nav/query/**`, `web/internal/marketdata/**`,
`db/migration/marketdata/V4__*.sql`.

- accept and reject follow the RFC, with `nav_change` and `nav-corrected` in one
  transaction; a failure leaves nothing
- each hold reason has a test; repeats and unknown IDs give 409 and 404
- reloading the old and new files after a correction holds nothing new
- two decisions on one key at once store one price

### 2.6 Jobs and reload. Status: Done
Review: full. Depends: 2.5.
Owns: main `marketdata/api/**`, `marketdata/internal/nav/job/**`,
`.../nav/store/**`, `.../nav/workflow/**`, `web/internal/marketdata/**`,
`db/migration/marketdata/V5__*.sql`.

- each stored price records the version of the reader that produced it (a `V5`
  column; rows stored earlier are marked as the first version)
- the job table, chain, reload, `history_from` update, the job events and requests are
  as in the RFC
- a reload of several files runs to the end; a zero skipped before is held; a newly
  followed fund is filled; coverage does not move
- a second unfinished job gets 409; cancel stops the chain; retrying a failed run
  resumes it; a repeated event starts no second run

### 2.7 Calculations. Status: Done
Review: full. Depends: none.
Owns: main `portfolio/internal/calc/**`.

- units, stamp duty, invested, value, gain and XIRR as in the RFC, `BigDecimal` only,
  no database or Spring
- the hand-worked example gives 22,464.00 and 8.00; the stamp duty case 79.996
- negative return, sells, different NAV dates, month ends and each no-XIRR case

### 2.8 Portfolio storage and allotment. Status: Done
Review: full. Depends: 2.1, 2.4, 2.7.
Owns: main `portfolio/api/**`, `portfolio/internal/**` except `calc`,
`db/migration/portfolio/**`, `application.yml`.

- tables, SIP rows, allotment, recalculation, the three event handlers, summary and
  history series are as in the RFC
- tests cover repeated events, skipped rows, entered units kept, a correction, an
  incomplete history and a sell above the units held
- the example passes end to end from stored NAVs; no amount appears in logs, events or
  delivery errors

### 2.9 Relay kill test. Status: Done
Review: full. Depends: 2.1.
Owns: test `engine/killtest/**`.

- killed during a handler and before commit: after restart the effect exists once and
  the delivery is `DONE`; passes five times; no child process left

### 2.10a Site design with the owner. Status: Done
Depends: none. To be done with the owner before any site task.
Owns: `docs/site-design.md`.

- the owner wants a very neat, good interface: the look, layout, navigation and graph
  style of every page are worked out together, with sketches or mock-ups
- the result is recorded and approved by the owner; any change to pages or API is put
  into RFC 0003 first

### 2.10 Site skeleton and Fund page. Status: Done
Review: full (security headers). Depends: 2.3, 2.10a; current Node.js LTS installed.
Owns: `web-ui/**`, `.gitignore`, main `platform/security/**`.

- `npm ci` and `npm run build` pass with output shown; versions locked; the build
  output and `node_modules` are ignored by Git
- at `http://127.0.0.1:8090/` the browser asks for the password; fund search and NAV
  graph work; the content security policy is set and nothing loads from another host
- a `POST` from the site passes CSRF; `mvn verify` passes without Node.js

### 2.11 Portfolio API. Status: Done
Review: full (real data). Depends: 2.8.
Owns: main `web/internal/portfolio/**`, `scripts/portfolio.ps1`.

- the portfolio requests behave as in the RFC, with validation, 401, 403, 404 and 409
  tests; DTOs only; no amount in logs or problem details
- the script adds a SIP and starts a backfill, so neither waits for the site; it asks
  for the password and prints no secret

### 2.12 Portfolio pages. Status: Done; owner checked
Review: light. Depends: 2.10a, 2.10, 2.11.
Owns: `web-ui/**` for Home and Transactions.

- totals, fund table, value against invested graph, pending rows, forms to add,
  correct and skip; the site calculates no figure
- the example entered through the forms (stamp duty 0) shows 22,464.00 and 8.00%,
  checked by hand against a local database with made-up NAVs

### 2.13 Backup script. Status: Done
Review: light. Depends: none.
Owns: `scripts/backup.ps1`, `.gitignore` entry for `data/backup/` if not covered.

- writes a dated dump, asks for the password, prints no secret; restoring into an
  empty scratch database is shown once

### 2.14 Held NAVs page. Status: Built; browser check by the owner pending
Review: light. Depends: 2.5, 2.10a, 2.12.
Owns: `web-ui/**` for Held NAVs.

- lists open rows; accept and reject work and show the refusal reason

### 2.15 Backfill of past NAVs. Status: Done
Review: full. Depends: 2.6, 2.8. The owner has accepted the publisher-terms risk
(ADR 0021); no permission has been obtained.
Owns: main `marketdata/internal/nav/job/**`, `.../nav/workflow/**`,
`.../nav/fetch/**`, `.../nav/store/**`, `web/internal/marketdata/**`,
`application.yml`.

- the publisher's terms are read again and the date and wording recorded in the RFC;
  this does not wait for permission, but a change in them is told to the owner before
  the first real run
- against a local server only: the target is the earliest SIP start date (409 with no
  SIP or with `backfill-enabled=false`), ranges walk back to it one at a time with at
  least 2 minutes between requests by default, only followed funds are stored,
  `files_from` and `history_from` move as in the RFC, a reload follows
- a kill mid-job loses and duplicates nothing; the online check asks the history host
- one full 31-day range of made-up data loads within the step timeout, with memory and
  time reported

### 2.15b First real backfill (owner). Status: Not started
Depends: 2.11, 2.13, 2.15. Does not wait for the site.

- backup taken, SIPs entered, one backfill run to the first SIP date; a few NAVs match
  the publisher's site

### 2.16 Owner acceptance. Status: Not started
Depends: 2.9, 2.12, 2.13, 2.14, 2.15b.

- one real fund's computed units compared with the statement and the stamp duty and
  decimals settings confirmed
- NAV and value graphs shown

### 2.17 XIRR cross-check against Excel. Status: Done
Review: light. Depends: 2.7.
Owns: new test files for `portfolio/internal/calc`.

- a few hundred generated cases agree with Excel's XIRR within a stated tolerance;
  the reference values are saved, so the test runs without Excel

### 2.18 Stale price warning. Status: Done
Review: light. Depends: 2.10.
Owns: `web-ui/**` for the fund card.

- a price more than a few days old (weekends and holidays allowed for) is marked
  stale beside its date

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

## Fund history and top funds tasks
From [RFC 0004](rfcs/0004-fund-history-and-top-funds.md), approved. Tasks, owned files and
criteria are in the RFC.

### R1 Check the real files. Status: Done
### R2 Category. Status: Done
### R3 Direct Growth backfill. Status: Done
### R4 Ranking calculations. Status: Done
### R5 Ranking service and API. Status: Done
### R6 Top funds page. Status: Done; owner checked with real funds
### R7 First real run (owner). Status: Done 2026-12-24; owner checked, one fund matched the fund house

## Phase 3 stock tasks
From [RFC 0005](rfcs/0005-stocks-and-shortlists.md), approved. Criteria and owned files are
in the RFC.

### 3.1 Source check (no code). Status: Done, except XBRL tags and price layout (owner files needed)
### 3.2 Companies. Status: Done
### 3.3 Fetcher and robots. Status: Done; not wired to anything until 3.4
### 3.4 Sites, documents, collect workflow. Status: Done; no web requests yet; file names must start with the ISIN
### 3.5 Statements, sheet import, review. Status: Done; no web requests yet
### 3.6 XBRL reader. Status: Reader done for general companies; banks and insurers not mapped; storage follows 3.5
### 3.7 Prices and actions. Status: Done; simple price layout only, no web requests yet
### 3.8 Scoring. Status: Done
### 3.9 Screen and shortlists. Status: Done; scores from stored figures and prices
### 3.10 API. Status: Done
### 3.11 Page design with owner. Status: Done
### 3.12 Pages. Status: Built; browser check by the owner pending
### 3.13 Load and accept (owner). Status: Not started

## Phase 4 tasks

From `docs/rfcs/0006-ai-filing-reader.md`, which gives files and acceptance criteria.

### 4.1 Layout check (no code). Status: Done: two companies and one bank report checked; findings in docs/research/report-layouts.md
### 4.2 PDF text, pages, images. Status: Done; page finding to be checked against real reports (4.1)
### 4.3 Table and label reading. Status: Done; labels and layouts to be checked against real reports (4.1)
### 4.4 Read workflow, held statements. Status: Done; every PDF reading is held
### 4.5 Automatic acceptance. Status: Done; off until measured (4.10)
### 4.6 Reading API. Status: Done
### 4.7 Accuracy. Status: Done
### 4.8 Page design with owner. Status: Done
### 4.9 Reading pages. Status: Done
### 4.10 Measure and switch on (owner). Status: Not started
### 4.11 Terms and model check (no code). Status: Done; trial use only
### 4.12 Model client. Status: Done; not yet tried against the real service
### 4.13 Risk notes. Status: Done; not yet tried against the real service
### 4.14 Explanations. Status: Done; not yet tried against the real service
### 4.15 Analysis API and pages. Status: Done; not tried in a browser or with the real service
### 4.16 OCR trial (no code). Status: Set aside by the owner 2026-12-24
### 4.17 OCR reading. Status: Set aside by the owner 2026-12-24
### 4.18 Measure OCR (owner). Status: Set aside by the owner 2026-12-24

## Phase 5 tasks

From [RFC 0007](rfcs/0007-repair-ask-and-alerts.md), which gives files and acceptance
criteria.

### 5.1 Contracts and shared files. Status: Done
### 5.2 Repair in the engine. Status: Done
### 5.3 Reading profiles. Status: Done
### 5.4 NAV repair. Status: Done; not tried with the real model
### 5.5 Ask. Status: Done
### 5.6 Alerts. Status: Done
### 5.7 Repair API. Status: Done
### 5.8 Score harness. Status: Done; the run with the real model is not done
### 5.9 Page design with owner. Status: Done
### 5.10 Ask page. Status: Done
### 5.11 Alerts on Overview. Status: Done
### 5.12 Engine page, real score (owner). Status: Page built; approving a repair not tried in a browser, score not run, Ask sources not checked by the owner

## Phase 6 tasks

Suggestions that match your interests, on Neo4j. Tasks, owned files and acceptance criteria:
[RFC 0008](rfcs/0008-recommendations.md#rollout) (approved 2027-01-01).

### 6.1 Neo4j check and install. Status: Done; installed and memory measured
### 6.2 Contracts and shared files. Status: Done
### 6.3 Page design with owner. Status: Done
### 6.6 Shortlist event. Status: Done
### 6.4, 6.5, 6.7 to 6.11. Status: Done; company tag seed file still empty
### 6.12 Evaluation. Status: Done; learning measured with simulated owners only
### 6.13 Owner acceptance. Status: Waiting for the owner

## Backlog: financial correctness

Recorded 2026-12-24. Starts only after phase 4. Each item is checked against the code before work begins.

### C1 Warn on old prices and mixed price dates in values and totals. Status: Done
### C2 XIRR: say why it cannot be shown; handle more than one answer. Status: Done
### C3 Check holdings again after a price is corrected; flag what no longer adds up. Status: Done
### C4 SIP payments: record confirmed or failed, so a failed payment never counts. Status: Done
### C5 History load: check each fund's dates are complete before marking them covered. Status: Done for held funds; gaps of 7 days or less are not detected
### C6 New scorecard version whenever a scoring rule changes. Status: Done; a test fails when a rule changes without a new version
### C7 Fund ranking: add volatility, rolling returns and time to recover from a fall. Status: Done
### C8 Restore a backup into a test database to show it works. Status: Script written; not yet run against a database (owner)
### C9 Compare computed units with a real account statement. Status: Waiting for a first SIP
