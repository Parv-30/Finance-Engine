# Architecture

This describes the code as it stands at the end of phase 1. Anything marked
"planned" is not built.

## Overview

One Spring Boot application (Java 21, Spring Boot 4.2.1, one Maven module) and one
PostgreSQL 17 database. The scheduler and the workers run inside the application
([ADR 0010](adr/0010-workers-inside-the-application.md)).

```mermaid
flowchart LR
  client["Browser, curl, engine.ps1"] -->|"HTTP on 127.0.0.1:8090"| web
  subgraph app["Spring Boot application"]
    web["web: trace ID, security, controllers"]
    engine["engine: scheduler, workers, lease recovery, run queries"]
    md["marketdata: NAV workflow, parsing, storage"]
    web --> engine
    web --> md
    engine -->|"calls step handlers"| md
  end
  engine --> db[("PostgreSQL: finance_engine")]
  md --> db
  md -->|"HTTPS"| amfi["AMFI NAV files"]
  md --> files[("data/nav: raw files, gzip")]
```

## Modules

| Module | Holds today | Planned | Schema |
|---|---|---|---|
| engine | Workflows, job queue, run history, outbox table, scheduler | Outbox relay, event consumers | `engine` |
| marketdata | Mutual fund NAVs | Share prices, fund holdings | `marketdata` |
| web | REST controllers | Site | none |
| filings | nothing | Documents and extracted figures | `filings` |
| research | nothing | Scores and shortlists | `research` |
| portfolio | nothing | SIPs and holdings | `portfolio` |
| ai | nothing | Model calls, rate limit, repair proposals | `ai` |

Each module has an `api` package, the only part other modules may use, and an
`internal` package. `web` has only `internal`. A module hands the engine a
`WorkflowDefinition` bean, and the engine calls its handlers without depending on
the module ([ADR 0005](adr/0005-modules-register-with-engine.md)).

### Allowed dependencies

`A --> B` means code in A may use B's `api` package. These are the rules the tests
enforce; today only `web` and `marketdata` use another module.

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
| `platform.security` | Login, access rules, CSRF, the `APP_PASSWORD` check |
| `platform.trace` | Trace IDs for requests and runs |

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

Steps run in order; there is no branching or compensation. The `aiRepairAllowed`
flag on a definition and the `EventHandler` interface are declared, but nothing
uses them yet.

A faulty set of definitions (no steps, duplicate names, two scheduled versions,
invalid retry or timeout values) stops startup.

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

### Outbox

Events are inserted into `engine.outbox` in the completion transaction. Nothing
reads the table yet (planned for phase 2), so rows accumulate.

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
- **Download.** Redirects are followed but never from HTTPS to HTTP, only status 200
  is accepted, the size is capped at 60 MB and the whole download has a 2 minute
  deadline. The file is named by its SHA-256, compressed and moved into place
  atomically ([ADR 0013](adr/0013-raw-downloads-kept-on-disk.md)).
- **Offline.** The online check opens a TCP connection to the host of the latest
  file and sends nothing. If a download fails and this check fails too, the step is
  deferred for 5 minutes without using an attempt.
- **Catch-up** ([ADR 0011](adr/0011-nav-catch-up-by-date-coverage.md)). The history
  range starts 7 days before `covered_through` (before today on the first run) and
  covers at most 31 days, never beyond today. A successful load moves
  `covered_through` forward. After a long gap, each run closes part of it.
- **Events.** A load that inserted rows emits `marketdata.nav-updated`, version 1,
  keyed by the file's SHA-256, with `source`, `fileSha256`, `fromDate`, `toDate`,
  `inserted` and `held`.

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
  readable -->|Yes| blocked{"Scheme and date blocked by conflicting prices?"}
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
the earlier price was not loaded yet; loading the file again would then hold it.

### Tables

```mermaid
erDiagram
  workflow_run ||--|{ step_run : has
  step_run ||--o{ step_attempt : has
  nav_scheme ||--o{ nav : has
  nav_file ||--o{ nav : "source of"
  nav_file ||--o{ nav_held : "source of"
```

| Table | Contents |
|---|---|
| `engine.workflow_run` | Runs; unique workflow name and run key |
| `engine.step_run` | Steps, also the job queue, with the lease |
| `engine.step_attempt` | One row per attempt |
| `engine.outbox` | Events not yet relayed |
| `marketdata.nav_file` | Each loaded file: hash, address, path, size, time |
| `marketdata.nav_scheme` | Scheme code, ISINs, name, plan, option |
| `marketdata.nav` | NAV by scheme and date, with source file and line |
| `marketdata.nav_held` | Held rows |
| `marketdata.nav_coverage` | The date history is loaded through |

NAVs are `numeric` in the database and `BigDecimal` in Java.

## Database

At startup Flyway runs once for each of the six schemas, with scripts from
`db/migration/<module>/` and a separate history table. Only `engine` (one script)
and `marketdata` (two) have scripts. Data access uses Spring JDBC, not JPA
([ADR 0006](adr/0006-jdbc-and-flyway-per-module.md)).

Pool size 5; connection wait and connect timeout 5 s; socket timeout 30 s;
`statement_timeout` 20 s; `lock_timeout` 10 s;
`idle_in_transaction_session_timeout` 30 s. These also apply to migrations.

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
In tests the scheduler and workers are off unless a test turns them on. The kill
tests start the application in a child process, destroy it mid-run and check the
result after a restart.

## HTTP interface

See the [API reference](api.md). The login is a single in-memory user with a BCrypt
hash. Only the health endpoints are open.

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
| `finance.marketdata.nav.schedule-enabled` | `true` |
| `finance.marketdata.nav.history-enabled` | `true` |
| `finance.marketdata.nav.latest-url` | the AMFI latest-NAV file |
| `finance.marketdata.nav.history-url` | the AMFI history report |
| `finance.marketdata.nav.zone` | `Asia/Kolkata` |
| `finance.marketdata.nav.cache-dir` | `data/nav` |
| `finance.marketdata.nav.max-bytes` | `62914560` |
| `finance.marketdata.nav.min-rows` | `10000` |
| `finance.marketdata.nav.max-held-percent` | `5` |
| `finance.marketdata.nav.overlap-days` | `7` |
| `finance.marketdata.nav.max-range-days` | `31` (at most 31, more than overlap plus 1) |

## Logging and shutdown

- Each request is logged with its method, path and status, never the query string or
  body
- Log lines for a request or a step carry its trace ID. A manual run takes the
  request's ID; a scheduled run gets a new one
- Logs are plain text by default. Boot's JSON format can be selected with
  `logging.structured.format.console=ecs`
- Shutdown is graceful, with a limit of 30 seconds

## Known limitations

- Held rows can be read but not accepted or removed
- There is no check for implausible day-to-day changes in a NAV
- The history download's maximum range is not confirmed, and catch-up has not been
  tried at the full 31 days against the publisher
- More than a few workers can run short of database connections (pool size 5);
  keep the default count of 2
- A download killed part way can leave a `download-*.part` file in the cache folder
- There are no circuit breakers or metrics beyond Actuator's defaults
