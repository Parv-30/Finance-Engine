# Architecture

This describes the code as it stands at the end of phase 2. Anything marked
"planned" is not built.

## Overview

One Spring Boot application (Java 21, Spring Boot 4.2.1, one Maven module), one
PostgreSQL 17 database and a React site served as static files. The scheduler,
workers and event relay run inside the application
([ADR 0010](adr/0010-workers-inside-the-application.md),
[ADR 0018](adr/0018-react-site-served-by-the-application.md)).

```mermaid
flowchart LR
  client["React site, curl, scripts"] -->|"HTTP on 127.0.0.1:8090"| web
  subgraph app["Spring Boot application"]
    web["web: trace ID, security, controllers, static files"]
    engine["engine: scheduler, workers, lease recovery, event relay"]
    md["marketdata: NAV workflows, parsing, storage, jobs"]
    pf["portfolio: SIPs, transactions, allotment, figures"]
    web --> engine
    web --> md
    web --> pf
    engine -->|"step handlers, events"| md
    engine -->|"events"| pf
    pf -->|"NavHistory"| md
  end
  engine --> db[("PostgreSQL: finance_engine")]
  md --> db
  pf --> db
  md -->|"HTTPS"| amfi["AMFI NAV files"]
  md --> files[("data/nav: raw files, gzip")]
```

## Modules

| Module | Holds today | Planned | Schema |
|---|---|---|---|
| engine | Workflows, job queue, run history, outbox, event relay, scheduler | | `engine` |
| marketdata | Mutual fund NAVs, held rows, reload and backfill jobs | Share prices | `marketdata` |
| portfolio | SIPs, transactions, allotment, value and XIRR | | `portfolio` |
| web | REST controllers; the application serves the built site | | none |
| filings | nothing | Documents and extracted figures | `filings` |
| research | nothing | Scores and shortlists | `research` |
| ai | nothing | Model calls, rate limit, repair proposals | `ai` |

Each module has an `api` package, the only part other modules may use, and an
`internal` package. `web` has only `internal`. A module hands the engine
`WorkflowDefinition` and `EventHandler` beans, and the engine calls them without
depending on the module ([ADR 0005](adr/0005-modules-register-with-engine.md)).

### Allowed dependencies

`A --> B` means code in A may use B's `api` package. These are the rules the tests
enforce; today only `web`, `marketdata` and `portfolio` use another module.

```mermaid
flowchart LR
  web --> engine
  web --> marketdata
  web --> filings
  web --> research
  web --> portfolio
  marketdata --> engine
  filings --> engine
  research --> engine
  portfolio --> engine
  ai --> engine
  filings --> ai
  research --> marketdata
  research --> filings
  portfolio --> marketdata
```

`engine` depends on no module. `portfolio` and `ai` do not depend on each other, and
`web` does not use `ai`.

### Shared code

`platform` is not a module. It owns no data and depends on no module.

| Package | Contents |
|---|---|
| `platform.time` | A UTC `Clock` bean |
| `platform.db` | The list of module schemas, per-module Flyway runs, the `DB_PASSWORD` check |
| `platform.security` | Login, access rules, CSRF, content security policy, the `APP_PASSWORD` check |
| `platform.trace` | Trace IDs for requests, runs and events |

### How boundaries are checked

The checks run with `mvn test` and need no database.

- ArchUnit rules on main classes:
  1. A module depends only on the modules shown above
  2. A module never uses another module's `internal`
  3. `api` packages do not depend on any `internal` package
  4. `platform` depends on no module
  5. Every class is in `platform`, a module's `api` or `internal`, or is the
     application class
  6. `web` does not use `java.sql`, `javax.sql` or Spring JDBC
- A source scan of SQL in strings and migration files fails when a module names
  another module's schema (after keywords such as `from`, `join`, `into` and
  `references`, in comma joins, in sequence functions and in `::regclass` casts)

The scan is a guard against mistakes, not a security control: the database does not
stop one module from reading another's schema.

## Workflow engine

### Contracts (`engine.api`)

| Type | Use |
|---|---|
| `WorkflowDefinition` | Name, version, ordered steps, optional `Schedule` |
| `StepDefinition`, `StepHandler`, `RetryPolicy` | One step, its code, retries and timeout |
| `StepResult` | Output, events, and database writes to apply on completion |
| `WorkflowLauncher` | Starts a run; the same name and run key give the same run |
| `EngineRuns` | Lists workflows and runs, retries a failed run |
| `Schedule`, `ReadinessCheck` | A daily run, started once the check passes |
| `PermanentStepException`, `StepDeferredException` | Fail at once; or wait without using an attempt |
| `EventPublisher` | Writes an event to the outbox inside the caller's transaction |
| `EventHandler`, `Event` | A named consumer of one event type and version |
| `DeadDeliveries` | Lists and retries deliveries that gave up |

Steps run in order; there is no branching or compensation. The `aiRepairAllowed`
flag on a definition is declared but nothing uses it yet.

A faulty set of definitions (no steps, duplicate names, two scheduled versions,
invalid retry or timeout values) stops startup, as does a consumer name registered
twice.

### Run and step states

```mermaid
stateDiagram-v2
  state "Step" as step {
    [*] --> READY
    READY --> RUNNING: claimed
    RUNNING --> SUCCEEDED: completed
    RUNNING --> READY: retry, deferral or expired lease
    RUNNING --> DEAD: permanent error or no attempts left
    DEAD --> READY: retry by the owner
  }
```

A run is `RUNNING` until its last step succeeds (`SUCCEEDED`) or a step goes `DEAD`
(`FAILED`). Retrying a `FAILED` run returns it to `RUNNING`.

### Executing a step

Steps run at least once; only the holder of the current lease can record a result
([ADR 0008](adr/0008-at-least-once-steps-fenced-completion.md)).

```mermaid
sequenceDiagram
  participant W as Worker
  participant DB as PostgreSQL
  participant H as Handler
  W->>DB: claim oldest due step (FOR UPDATE SKIP LOCKED), set lease token
  W->>H: run on a virtual thread, under the run's trace ID
  loop while running
    W->>DB: heartbeat, only if the token still matches
  end
  H-->>W: StepResult
  W->>DB: one transaction: mark succeeded where token matches, apply writes, insert events, add next step
  Note over W,DB: no matching row means nothing is applied
```

- A failure is retried after
  `min(initialBackoff * multiplier^(attempt-1), maxBackoff)`
- A handler that overruns its timeout is interrupted and recorded as `TIMED_OUT`
- A separate loop takes back steps whose lease expired, which uses up an attempt
- A step whose workflow version is no longer registered goes `DEAD`
- On shutdown, workers stop claiming, wait up to 25 seconds, then interrupt;
  lease expiry recovers what is left
- The loops slow down, up to 30 seconds or their own interval, while passes fail

### Daily scheduling

There is no time of day ([ADR 0015](adr/0015-daily-run-when-first-online.md)).

```mermaid
flowchart TD
  tick["Tick: at startup, then every 30 s"] --> exists{"Run keyed daily:today exists?"}
  exists -->|Yes| stop["Nothing"]
  exists -->|No| ready{"Readiness check passes?"}
  ready -->|No| stop
  ready -->|Yes| start["Start the run"]
```

`today` is the date in the schedule's time zone. Days on which the application never
ran or was never online get no run.

### Event delivery

Events are written to `engine.outbox` in the transaction that causes them. One relay
thread delivers them ([ADR 0016](adr/0016-event-relay-with-delivery-per-consumer.md)).

```mermaid
sequenceDiagram
  participant R as Relay
  participant DB as PostgreSQL
  participant H as Consumer
  R->>DB: fan out: one PENDING delivery per consumer, mark the event published
  R->>DB: lock one due delivery (SKIP LOCKED)
  R->>H: handle, in the same transaction
  H->>DB: the consumer's writes
  R->>DB: mark DONE and commit
  Note over R,DB: on an exception all of it rolls back, then an attempt is recorded
```

- A failed delivery waits 10 s, then 3 times longer each time, at most 1 hour; after
  5 attempts it is `DEAD`, and other deliveries continue
- Only the exception's class name is stored and logged
- A consumer added after an event was fanned out does not receive it
- A delivery for a consumer that is no longer registered stays waiting
- Published events and finished deliveries are not deleted

| Event, version 1 | Written by | Consumers |
|---|---|---|
| `marketdata.nav-updated` | A load that inserted rows | `portfolio.allot` |
| `marketdata.nav-corrected` | Accepting a held row that changes a price | `portfolio.reallot` |
| `marketdata.nav-job-advanced` | A backfill or reload run | `marketdata.nav-job` |
| `marketdata.nav-job-finished` | The last run of a job | `portfolio.allot-after-job` |

The portfolio consumers ignore the payload. Each one creates the SIP purchases that
have fallen due and allots from what is stored, so a repeated or missed event is made
up by the next.

## NAV collection

Workflow `marketdata.nav-collection`, version 1.

```mermaid
flowchart LR
  a["fetch-latest"] --> b["load-latest"] --> c["fetch-history"] --> d["load-history"]
  a -.-> files[("data/nav")]
  c -.-> files
  b -.-> tables[("marketdata tables")]
  d -.-> tables
  b -.-> event["event marketdata.nav-updated"]
  d -.-> event
```

| Step | Attempts | First retry after | Factor | Timeout |
|---|---|---|---|---|
| fetch steps | 5 | 5 minutes | 3 (at most 2 hours) | 3 minutes |
| load steps | 3 | 1 minute | 3 (at most 2 hours) | 3 minutes |

- **Source.** Everything specific to the publisher is behind the `NavSource`
  interface; `AmfiNavSource` is the only implementation.
- **Download.** Only status 200 is accepted, the size is capped at 60 MB and the
  whole download has a 2 minute deadline. The daily run follows redirects, but never
  from HTTPS to HTTP; a backfill follows none. The file is named by its SHA-256,
  compressed and moved into place atomically
  ([ADR 0013](adr/0013-raw-downloads-kept-on-disk.md)).
- **Offline.** The online check opens a TCP connection to the source's host and
  sends nothing. If a download fails and this check fails too, the step is deferred
  for 5 minutes without using an attempt.
- **Catch-up** ([ADR 0011](adr/0011-nav-catch-up-by-date-coverage.md)). The history
  range starts 7 days before `covered_through` (before today on the first run) and
  covers at most 31 days, never beyond today. A successful load moves
  `covered_through` forward. After a long gap, each run closes part of it.

### Checks

A whole file is rejected, and nothing from it is stored, if the header line is not
the expected one, if it has too few data rows (latest: 10,000; history: 1), or if
more than 5 percent of its data rows would be held.

Otherwise each data row is sorted
([ADR 0012](adr/0012-stored-navs-are-never-overwritten.md)):

```mermaid
flowchart TD
  row["Data row"] --> readable{"Readable, and not dated in the future?"}
  readable -->|No| held["Held"]
  readable -->|Yes| replaced{"A value the owner replaced?"}
  replaced -->|Yes| ignored["Ignored"]
  replaced -->|No| blocked{"Scheme and date blocked by conflicting prices?"}
  blocked -->|Yes| held
  blocked -->|No| zero{"NAV is zero?"}
  zero -->|Yes| priced{"Price on an earlier date, or for this date?"}
  priced -->|Yes| held
  priced -->|No| skip["Skipped and counted"]
  zero -->|No| stored{"Different price already stored?"}
  stored -->|Yes| held
  stored -->|No| keep["Inserted, or already there"]
```

A key is blocked when nothing is stored for it and either a file gives it two
different prices or a conflict was recorded before. Held reasons are listed in the
[API reference](api.md#get-apiv1marketdatanavsheld). A zero can be skipped because
the earlier price was not loaded yet; a reload then judges it again.

### Held rows

A load never overwrites a price. Only the owner's accept does
([ADR 0017](adr/0017-owner-may-correct-a-stored-nav.md)): in one transaction it
stores the price, adds a `nav_change` row with the old value, resolves the held rows
and publishes `marketdata.nav-corrected`.

## Reload and backfill jobs

A job is a chain of runs: each run does one file or one range, and writes
`marketdata.nav-job-advanced`, whose consumer starts the next (run key
`job-<id>-<sequence>`). Only one job can be unfinished.

```mermaid
flowchart TD
  start["Owner starts a backfill"] --> fetch["fetch-range: at most 31 days before what the files cover"]
  fetch --> load["load-range: store followed funds only"]
  load --> more{"Target date reached?"}
  more -->|No| event["nav-job-advanced"] --> fetch
  more -->|Yes| reload["Reload job: one stored file per run, oldest first"]
  reload --> done["Extend the history of the funds; nav-job-finished"]
  fetch -->|"refusal: 3xx, 4xx or 503"| cancelled["Job cancelled, run fails"]
```

- `marketdata.nav-backfill` has the steps `fetch-range` and `load-range`, with the
  same retry settings as the daily fetch and load; `marketdata.nav-reload` has
  `reload-file`
- The target is the start date of the earliest SIP
  ([ADR 0019](adr/0019-past-navs-for-followed-funds-only.md),
  [ADR 0021](adr/0021-past-navs-downloaded-at-the-owners-risk.md)). A backfill needs
  a range of history already loaded by the daily run
- At least `backfill-gap` (2 minutes) passes between requests; the time is recorded
  before each one, so a restart still waits. Below 2 minutes the application does not
  start unless the history address is on this computer
- The raw file is kept whole and marked, so that a reload of it also stores followed
  funds only
- With backfill switched off, a running backfill's next run fails; the job stays
  unfinished until cancelled
- A failed run stops the chain until that run is retried

**History completeness.** Every fund is complete from `nav_coverage.full_from` to
`covered_through`. A followed fund (one recorded in the portfolio) is complete from
`followed_scheme.history_from` once a reload has set it.

## Portfolio

```mermaid
flowchart LR
  save["SIP or transaction saved"] --> refresh
  events["NAV events"] --> refresh
  refresh["Create due purchases, allot units"] --> rows[("portfolio.sip, portfolio.txn")]
  refresh -->|"allotmentNav"| nav["marketdata.api NavHistory"]
  read["summary, history"] --> rows
  read --> nav
```

- A SIP creates one `BUY` for each month that has fallen due, on its day or the last
  day of a shorter month. Existing rows are not recreated
- **Units** from the statement are kept as entered. Otherwise
  `units = (amount - stamp duty) / NAV`, rounded half up to 3 places
  ([ADR 0020](adr/0020-stored-units-and-decimal-xirr.md))
- **Which NAV:** the first stored NAV on or after the trade date, only if the fund's
  history is complete from that date, the NAV is within coverage and at most 10 days
  later, and no held row leaves a gap in between. Otherwise the row stays `PENDING`
- Figures are worked out on each request, in `BigDecimal`. XIRR is solved by
  bisection on a daily growth factor, and left empty when there is no single rate
- The calculations are checked against a hand-worked example and against saved
  Excel XIRR answers for made-up cash flows. They have not been checked against a
  real account statement

## Website

React with TypeScript and the uPlot chart library, built by Vite from `web-ui/`
into `src/main/resources/static/`. No Node.js process runs with the application.

| Page | Data |
|---|---|
| Overview | `portfolio/summary`, `portfolio/history`, SIPs, transactions |
| Funds | `marketdata/schemes`, `marketdata/navs` |
| Investments | SIPs and transactions, with forms |
| Review | `marketdata/navs/held`, accept and reject |

The site formats figures and does not calculate them. It has no page for runs, jobs
or dead deliveries.

## Tables

```mermaid
erDiagram
  workflow_run ||--|{ step_run : has
  step_run ||--o{ step_attempt : has
  outbox ||--o{ event_delivery : "delivered as"
  nav_scheme ||--o{ nav : has
  nav_file ||--o{ nav : "source of"
  nav_file ||--o{ nav_held : "source of"
  nav_held ||--o{ nav_change : "accepted as"
  sip ||--o{ txn : creates
```

| Table | Contents |
|---|---|
| `engine.workflow_run` | Runs; unique workflow name and run key |
| `engine.step_run` | Steps, also the job queue, with the lease |
| `engine.step_attempt` | One row per attempt |
| `engine.outbox` | Events |
| `engine.event_delivery` | One row per event and consumer |
| `marketdata.nav_file` | Each loaded file: hash, address, path, size, time |
| `marketdata.nav_scheme` | Scheme code, ISINs, name, plan, option |
| `marketdata.nav` | NAV by scheme and date, with source file and line |
| `marketdata.nav_held` | Held rows and the decision on each |
| `marketdata.nav_change` | Prices the owner set, with the old value |
| `marketdata.nav_coverage` | The dates history and stored files cover |
| `marketdata.followed_scheme` | Funds in the portfolio and how far back each is complete |
| `marketdata.nav_job` | Reload and backfill jobs |
| `portfolio.sip` | SIPs |
| `portfolio.txn` | Purchases and sales, with units and their source |

NAVs, amounts and units are `numeric` in the database and `BigDecimal` in Java.

## Database

At startup Flyway runs once for each of the six schemas, with scripts from
`db/migration/<module>/` and a separate history table. `engine` has two scripts,
`marketdata` five and `portfolio` one. Data access uses Spring JDBC, not JPA
([ADR 0006](adr/0006-jdbc-and-flyway-per-module.md)).

Pool size 5; connection wait and connect timeout 5 s; socket timeout 30 s;
`statement_timeout` 20 s; `lock_timeout` 10 s;
`idle_in_transaction_session_timeout` 30 s. These also apply to migrations.

`scripts/backup.ps1` writes an unencrypted `pg_dump` of the database to
`data/backup/`.

### Test database protection

```mermaid
flowchart TD
  start["Application started from the test classpath"] --> force["Set the datasource to the test database"]
  force --> check{"current_database() is finance_engine_test?"}
  check -->|No| fail["Fail before changing anything"]
  check -->|Yes| lock["Once per test JVM: take an advisory lock, drop the six schemas"]
  lock --> migrate["Flyway migrates"]
  migrate --> truncate["Before each @DatabaseTest method: check again, truncate module tables"]
```

This protection is in test code; the `finance` role has access to both databases.
In tests the scheduler, workers and relay are off unless a test turns them on. The
kill tests start the application in a child process, destroy it mid-run and check
the result after a restart. The site has its own tests (`npm test` in `web-ui/`);
`mvn verify` does not build or test it.

## HTTP interface and security

See the [API reference](api.md). The login is a single in-memory user with a BCrypt
hash. Only the health endpoints are open. The content security policy is
`default-src 'self'`. Portfolio values are kept out of paths, events and logs, and
nothing is sent to an AI model (there are no AI calls).

## Settings

Set in `.env`, as environment variables or on the command line. A bad value stops
startup.

| Property | Default |
|---|---|
| `finance.engine.scheduler.enabled` | `true` |
| `finance.engine.scheduler.tick` | `30s` |
| `finance.engine.workers.enabled` | `true` |
| `finance.engine.workers.count` | `2` (1 to 8) |
| `finance.engine.workers.poll` | `1s` |
| `finance.engine.lease.duration` | `30s` |
| `finance.engine.lease.heartbeat` | `10s` (at most half the duration) |
| `finance.engine.recovery-interval` | `10s` |
| `finance.engine.relay.enabled` | `true` |
| `finance.engine.relay.poll` | `1s` |
| `finance.engine.relay.max-attempts` | `5` |
| `finance.marketdata.nav.schedule-enabled` | `true` |
| `finance.marketdata.nav.history-enabled` | `true` |
| `finance.marketdata.nav.backfill-enabled` | `true` |
| `finance.marketdata.nav.backfill-gap` | `2m` |
| `finance.marketdata.nav.latest-url` | the AMFI latest-NAV file |
| `finance.marketdata.nav.history-url` | the AMFI history report |
| `finance.marketdata.nav.zone` | `Asia/Kolkata` |
| `finance.marketdata.nav.cache-dir` | `data/nav` |
| `finance.marketdata.nav.max-bytes` | `62914560` |
| `finance.marketdata.nav.min-rows` | `10000` |
| `finance.marketdata.nav.max-held-percent` | `5` |
| `finance.marketdata.nav.overlap-days` | `7` |
| `finance.marketdata.nav.max-range-days` | `31` (at most 31, more than overlap plus 1) |
| `finance.portfolio.stamp-duty-percent` | `0.005` (unconfirmed) |
| `finance.portfolio.stamp-duty-from` | `2020-07-01` (unconfirmed) |
| `finance.portfolio.unit-decimals` | `3` (unconfirmed) |
| `finance.portfolio.allotment-max-days` | `10` |
| `finance.portfolio.zone` | `Asia/Kolkata` |
| `finance.portfolio.earliest-date` | `1995-01-01` |

## Logging and shutdown

- Each request is logged with its method, path and status, never the query string or
  body
- Log lines for a request, a step or an event delivery carry its trace ID. A manual
  run takes the request's ID; a scheduled run gets a new one
- Logs are plain text by default. Boot's JSON format can be selected with
  `logging.structured.format.console=ecs`
- Shutdown is graceful, with a limit of 30 seconds

## Known limitations

- No real backfill has been run, and computed units have not been compared with a
  statement
- A SIP cannot be deleted, and its fund, day and start date cannot be changed
- The history download's maximum range is not confirmed, and neither catch-up nor
  backfill has been tried at the full 31 days against the publisher
- There is no check for implausible day-to-day changes in a NAV
- Dividend payouts, fund switches, tax and statement import are not handled
- More than a few workers can run short of database connections (pool size 5);
  keep the default count of 2
- A download killed part way can leave a `download-*.part` file in the cache folder
- Backups are manual and not encrypted
- There are no circuit breakers or metrics beyond Actuator's defaults
