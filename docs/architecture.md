# Architecture

This describes the code on `main` at the end of phase 6. The website is titled
Parv Finance Gallery.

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
    md["marketdata: NAVs, share prices, corporate actions, jobs"]
    pf["portfolio: SIPs, transactions, allotment, figures"]
    fl["filings: companies, documents, statements, PDF reader, risk notes"]
    rs["research: fund rankings, company scores, shortlists, explanations"]
    ai["ai: language model client, off by default"]
    it["interests: topics, activity, suggestions"]
    web --> it
    engine -->|"events"| it
    it -->|"companies"| fl
    it -->|"fund catalogue"| md
    it -->|"shortlists, fund rankings"| rs
    it --> ai
    fl --> ai
    rs --> ai
    md --> ai
    web --> engine
    web --> md
    web --> pf
    web --> fl
    web --> rs
    engine -->|"step handlers, events"| md
    engine -->|"events"| pf
    engine -->|"step handlers"| fl
    engine -->|"step handlers"| rs
    pf -->|"NavHistory"| md
    rs -->|"prices, fund catalogue"| md
    rs -->|"companies, statements"| fl
  end
  engine --> db[("PostgreSQL: finance_engine")]
  md --> db
  pf --> db
  fl --> db
  rs --> db
  md -->|"HTTPS"| amfi["AMFI NAV files"]
  fl -->|"HTTPS, off by default"| sites["Company websites the owner permitted"]
  md --> files[("data/nav, data/prices/inbox")]
  fl --> docs[("data/filings and its inbox")]
  ai --> db
  ai -.->|"HTTPS, off by default"| nvidia["NVIDIA API"]
  it --> db
  it -.->|"Bolt, off by default"| neo[("Neo4j, optional")]
```

## Modules

| Module | Holds | Schema |
|---|---|---|
| engine | Workflows, job queue, run history, outbox, event relay, scheduler | `engine` |
| marketdata | Mutual fund NAVs, share prices, corporate actions, held rows, reload and backfill jobs | `marketdata` |
| portfolio | SIPs, transactions, allotment, value and XIRR | `portfolio` |
| filings | Companies, site register, downloader, documents, statements, XBRL reader, PDF reader, accuracy, risk notes | `filings` |
| research | Fund rankings, company scores, rule sets, saved shortlists, explanations | `research` |
| ai | Language model client, limits, call log | `ai` |
| interests | Topics, company tags, activity, learned strengths, suggestions, graph sync | `interests` |
| web | REST controllers; the application serves the built site | none |

Each module has an `api` package, the only part other modules may use, and an
`internal` package. `web` has only `internal`. A module hands the engine
`WorkflowDefinition` and `EventHandler` beans, and the engine calls them without
depending on the module ([ADR 0005](adr/0005-modules-register-with-engine.md)).

### Allowed dependencies

`A --> B` means code in A may use B's `api` package. These are the rules the tests
enforce. One allowed arrow is not used: `ai` to `engine`.

```mermaid
flowchart LR
  web --> engine
  web --> marketdata
  web --> filings
  web --> research
  web --> portfolio
  marketdata --> engine
  marketdata --> ai
  filings --> engine
  research --> engine
  portfolio --> engine
  ai --> engine
  filings --> ai
  research --> ai
  research --> marketdata
  research --> filings
  portfolio --> marketdata
  web --> interests
  interests --> engine
  interests --> marketdata
  interests --> filings
  interests --> research
  interests --> ai
```

Only `web` uses `interests`, and `interests` cannot use `portfolio`, so the build shows
that portfolio data is not an input to suggestions
([ADR 0034](adr/0034-interests-module-with-neo4j-projection.md)).

`engine` depends on no module. `portfolio` and `ai` do not depend on each other, and
`web` does not use `ai` ([ADR 0029](adr/0029-research-may-use-ai.md),
[ADR 0031](adr/0031-repair-sends-public-file-lines-without-a-preview.md)).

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
  7. `org.neo4j` is used only in `interests.internal.graph`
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
| `StepRepair`, `FailedStep`, `RepairOutcome` | How a module repairs a dead step |
| `Repairs` | Lists, approves and rejects repairs |

Steps run in order; there is no branching or compensation. A `StepRepair` is accepted
only for a workflow whose definition has `aiRepairAllowed`; otherwise startup stops.
Only `marketdata.nav-collection` has one.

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

There is no time of day ([ADR 0015](adr/0015-daily-run-when-first-online.md)). Only
the NAV collection has a schedule.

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
| `engine.step-dead` | The transaction that makes a step `DEAD`; holds the run ID and step name, no error text | `engine.repair-starter` |

| `research.shortlist-saved` | Saving a shortlist; holds its ID | `interests.shortlisted` |
| `interests.changed` | A hint, an action, a company tag change, or shortlisted companies; holds `{}` | `interests.learn` |

The portfolio consumers ignore the payload. Each one creates the SIP purchases that
have fallen due and allots from what is stored, so a repeated or missed event is made
up by the next. `filings` and `ai` publish no events.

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

## Repair

A repair changes no code, address, check or stored figure
([ADR 0030](adr/0030-repair-is-data-checked-by-code-and-approved.md)).

```mermaid
flowchart TD
  dead["Step goes DEAD"] --> event["event engine.step-dead"]
  event --> run["engine.repair run, step examine<br/>(only if the workflow has a StepRepair)"]
  run --> kind{"Which step?"}
  kind -->|"fetch, temporary failure"| once{"Already retried this run?"}
  once -->|No| retried["RETRIED: run again in 1 hour"]
  once -->|Yes| no["NOT_REPAIRABLE, with a reason"]
  kind -->|"fetch, permanent failure"| no
  kind -->|"load"| file{"Saved file looks like a table<br/>with a changed layout?"}
  file -->|No| no
  file -->|Yes| rules{"Columns headed by the<br/>publisher's names?"}
  rules -->|Yes| verify
  rules -->|No| model["Ask the model which column is which<br/>(at most 2 calls for a header)"]
  model -->|"usable reply"| verify{"All checks pass against<br/>stored data?"}
  model -->|"AI off or no usable reply"| no
  verify -->|No| no
  verify -->|Yes| proposed["PROPOSED"]
  proposed -->|"owner approves"| applied["APPLIED: store the profile,<br/>retry the run, one transaction"]
  proposed -->|"owner rejects"| rejected["REJECTED"]
```

- The `engine.repair` step has 3 attempts and a 10 minute timeout, and is never itself
  repaired. An examination that is killed or repeated leaves one result or none. A
  model limit defers it.
- One open proposal for each workflow and fault; one automatic retry for each run.
- **Reading profile** (`marketdata.read_profile`): for one layout and header line, a
  separator, a date format and eight column positions. It converts the file line by
  line into the built-in layout, then the unchanged parser and load checks apply. It is
  used only for files with its exact header, including reloads of them.
- **Checks.** Enough rows; held rows within `max-held-percent`; 99% of stored funds
  with the same ISINs; 95% with the same name, plan and option; 99% of same-date prices
  equal; 95% of the other funds within 20% of their last price; dates not in the future
  and, for history, inside the range asked for; in a latest file, 99% not older than
  stored; and no second column that could be the price. The thresholds are constants.
  With nothing stored to compare, nothing is proposed.
- **What is sent** to the model (purpose `nav-repair`): the field descriptions, the
  header line and three data rows, each cut to 500 characters. The reply is one
  `field=number` line per field; a bad reply is discarded and asked once more.
- `marketdata.repair_header` keeps, per layout and header, the calls made, a usable
  reply and whether the owner rejected a fix. A rejection is copied there at the next
  examination of that header, from the 100 newest repairs.
- **Score.** `src/test/java/com/financeengine/repairscore/` holds 20 made-up faults.
  The build runs them with code only and with a scripted model and fails on a harmful
  fix. `scripts/score-repair.ps1` runs them with the real model; **it has not been
  run**, so there is no `docs/research/repair-score.md`.

## Ask

`web/internal/ask` recognises a topic and a followed company or a fund from word lists
(`resources/ask/`), reads the modules' `api` interfaces and attaches sources
([ADR 0032](adr/0032-ask-is-code-only.md)). It works out no financial figure. The answer
types refuse a line without a source. `web` may not use `ai`, and Ask only reads, so no
question reaches a model.

```mermaid
flowchart LR
  q["POST /api/v1/ask"] --> match["Word lists and names"]
  match --> fl["filings.api"]
  match --> rs["research.api"]
  match --> md["marketdata.api"]
  match --> pf["portfolio.api"]
  match --> gl["Glossary"]
  match --> a["Lines with numbered sources,<br/>choices, what is missing"]
```

## Alerts

`GET /api/v1/alerts` is worked out on each request, with no table, job or event
([ADR 0033](adr/0033-alerts-are-not-stored.md)). `portfolio.api.PortfolioAlerts` gives
fund falls and stuck purchases, `research.api.ShortlistAlerts` share falls and
`marketdata.api.NavFreshness` old NAVs (`newerThan` returns the newest NAV date only if
it is older than the given days). `web/internal/alerts` words them, and itself checks
whether the prices cover the period well enough for a fall to be judged. Each part is
tried on its own; one that fails becomes a `NOT_CHECKED` alert. The kinds are listed in
the [API reference](api.md#alerts).

## Reload and backfill jobs

A job is a chain of runs: each run does one file or one range, and writes
`marketdata.nav-job-advanced`, whose consumer starts the next (run key
`job-<id>-<sequence>`). Only one job can be unfinished.

```mermaid
flowchart TD
  start["Owner starts a backfill"] --> fetch["fetch-range: at most 31 days before what the files cover"]
  fetch --> load["load-range: store the job's funds only"]
  load --> more{"Target date reached?"}
  more -->|No| event["nav-job-advanced"] --> fetch
  more -->|Yes| reload["Reload job: one stored file per run, oldest first"]
  reload --> done["Extend the history of the funds; nav-job-finished"]
  fetch -->|"refusal: 3xx, 4xx or 503"| cancelled["Job cancelled, run fails"]
```

- `marketdata.nav-backfill` has the steps `fetch-range` and `load-range`, with the
  same retry settings as the daily fetch and load; `marketdata.nav-reload` has
  `reload-file`
- A backfill has one of two scopes. `HELD` goes back to the start date of the
  earliest SIP and stores followed funds
  ([ADR 0019](adr/0019-past-navs-for-followed-funds-only.md),
  [ADR 0021](adr/0021-past-navs-downloaded-at-the-owners-risk.md)).
  `DIRECT_GROWTH` also stores every Direct Growth fund, for the fund rankings, going
  back five years and 14 days
  ([ADR 0022](adr/0022-past-navs-for-all-direct-growth-funds.md)). A backfill needs a
  range of history already loaded by the daily run
- At least `backfill-gap` (2 minutes) passes between requests; the time is recorded
  before each one, so a restart still waits. Below 2 minutes the application does not
  start unless the history address is on this computer
- The raw file is kept whole and marked, so that a reload of it stores the same
  funds
- With backfill switched off, a running backfill's next run fails; the job stays
  unfinished until cancelled
- A failed run stops the chain until that run is retried

**History completeness.** Every fund is complete from `nav_coverage.full_from` to
`covered_through`. A followed fund (one recorded in the portfolio) is complete from
`followed_scheme.history_from` once a reload has set it. A reload sets it only as far
back as the fund's prices run with no break longer than 7 days; shorter breaks are not
detected.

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
- A SIP purchase can be marked `CONFIRMED` or `FAILED`; a failed one is skipped
- Figures are worked out on each request, in `BigDecimal`. XIRR is solved by
  bisection on a daily growth factor, and left empty, with a reason, when there is no
  single rate
- Sells larger than the units held on their date are listed for checking
- The calculations are checked against a hand-worked example and against saved
  Excel XIRR answers for made-up cash flows. They have not been checked against a
  real account statement

## Fund rankings

`research` compares open-ended Direct Growth funds within their category, using
`marketdata`'s fund catalogue and stored NAVs. The score, the exclusions and the
limits of the method are described in the [user guide](user-guide.md#top-funds). A result
is worked out on request and kept in memory until the loaded date range changes;
nothing is stored. Each fund also gets volatility, rolling one-year returns and
recovery time, which are not part of the score.

## Companies and documents

`filings` owns the company. `marketdata` knows only ISINs, so `research` and `web`
pass all of a company's ISINs when asking for prices. A database trigger refuses to
delete a company.

```mermaid
flowchart LR
  site["Permitted company site"] -->|"filings.collect-site"| docs["Documents, named by SHA-256"]
  inbox["data/filings/inbox"] -->|"inbox scan"| docs
  docs -->|"read-xbrl request"| xbrl["XBRL reader"]
  sheet["Typed CSV sheet in the inbox"] -->|"sheets import"| checks
  xbrl --> checks{"Checks"}
  checks -->|"pass"| ok["ACCEPTED"]
  checks -->|"any failure"| held["HELD"]
  held -->|"accept with a note"| ok
  held -->|"reject"| no["REJECTED"]
  docs -->|"filings.read-pdf"| pdf["PDF reader"]
  pdf -->|"held, unless switched on and proven"| held
  pdf -.->|"automatic acceptance, off by default"| ok
```

### Collecting from a company site

Workflow `filings.collect-site`, version 1, started by the owner for one company. It
is not scheduled. Scraping is off unless `finance.filings.scrape-enabled` is `true`.

| Step | Does |
|---|---|
| `list` | Checks the site entry and `robots.txt`, reads the listing page and records links ending `.pdf`, `.xml`, `.xbrl` or `.zip` as `LISTED` documents |
| `download` | Fetches listed documents within the run's request limit; the rest wait for the next run |

Each step has 3 attempts and a 40 minute timeout. A failure reported by the
downloader is not retried. Every request passes through one class (`Fetcher`):

- The entry's verdict must be `ALLOWED`, or `UNCLEAR` with the risk accepted, and
  its state `ACTIVE`
- `GET` over HTTPS only, to the listing host and the entry's document hosts, also
  after a redirect. Hosts that resolve to this computer or a private network are
  refused
- `nseindia.com`, `bseindia.com` and their subdomains are refused in code, whatever
  an entry says
- `robots.txt` is obeyed; a 404 means no rules, and any other failure to read it
  means no request to that host
- One request at a time, at least 10 seconds apart (or the site's `Crawl-delay` up
  to 60 seconds), at most 6 per run including `robots.txt` and redirects
- The name sent is `finance-engine/<version> (automated; personal research)`
- A refusal (401, 403, 429, 503, or a web page where a document was expected) sets
  the entry to `BLOCKED` until the owner reactivates it
- A body is written to disk as it arrives and capped at 80 MB

Links that a page builds with JavaScript are not seen.

### Statements

A statement is one company, period end, basis (`STANDALONE` or `CONSOLIDATED`) and
revision, for 12 months. Every figure has its document and either a page (sheet or
PDF) or a tag and context (XBRL). An item with no row is unknown; a zero is a row.

A statement is **held** when any of these fails, with a tolerance of 2 units of the
reported scale:

- every item required for the company's industry is present
- total assets = equity + minority interest + total liabilities (a bank's may
  include the minority interest in the liabilities)
- revenue + other income - total expenses + exceptional items = profit before tax
- profit before tax - tax + other after tax = profit after tax
- no money item is more than 50 times, or less than a fiftieth of, the last accepted
  earlier year
- for XBRL, the file's ISIN, or its symbol when it names no ISIN, belongs to the
  company

A different set of values is stored as the next revision; the same statement again
adds nothing. Database triggers refuse to change or delete a recorded statement or
its figures: the one change allowed is the owner's decision on a held one. Readers
asking "as of" a date see the latest accepted revision whose publication date (or,
without one, the day it was recorded) is not later.

The **XBRL reader** takes the annual periods of a result file of at most 32 MB,
mapping tags from a resource file. It reads general companies, banks and NBFCs;
insurers are not mapped. A value it cannot take without guessing is left out or
holds the statement. It works out the share count as paid-up capital divided by face
value.

## Share prices and corporate actions

Prices are imported from `.csv` files the owner puts in `data/prices/inbox/`
(header `isin,trade_date,close,source`); nothing is downloaded, and exchange price
file layouts are not read. A stored close is never overwritten by an import: a
different value is held, and only the owner's accept replaces it, keeping the old
one in `price_change`.

Original closes are stored and adjusted ones are worked out on read:

| Action | Effect on prices before the ex date |
|---|---|
| `SPLIT`, `BONUS` | Multiplied by the factor from the recorded ratio |
| `RIGHTS`, `MERGER`, `DEMERGER` | Multiplied by the owner's factor; without one, nothing earlier is shown adjusted |
| `DIVIDEND` | Recorded, not adjusted |

A move of more than 40 percent between two stored days with no action recorded is
flagged. Actions are entered by hand and cancelled, never deleted.

## Scores and shortlists

Scores are calculated by code on each request, from accepted statements and stored
closes. The scorecard in use is `research/scorecard-2.properties`, version 2. Its
numbers are those of version 1; the new version records that a lender is scored without
capital adequacy when it is unknown and that a bank's own bad-loan ratio may be used.
Saved shortlists name the version they were made with. A test
(`ScoringRulesVersionTest`) holds each version to its recorded rules, so a changed rule
fails the build until there is a new version.

```mermaid
flowchart LR
  st["filings: accepted annual statements"] --> score["Scorecard"]
  pr["marketdata: latest close and adjustment factors"] --> score
  score --> one["Company score"]
  score --> screen["Screen: passed, failed, not judged"]
  screen -->|"save"| snap[("research.shortlist, never changed")]
```

| Component (weight) | General | Banks and NBFCs |
|---|---|---|
| Quality (30) | ROE, ROCE | ROA, ROE |
| Growth (20) | 3-year revenue and profit growth | 3-year advances and profit growth |
| Risk (25) | Debt to equity, interest cover | Net NPA, capital adequacy |
| Valuation (25) | P/E, P/B | P/E, P/B |

- Consolidated statements are used if the company has any accepted one, else
  standalone, never both. The exception: a bank whose consolidated statement has no
  net NPA ratio takes it from the standalone statement of the same period end
- A component is unknown if any of its metrics is unknown, except that an unknown
  capital adequacy is left out and the answer says so. The overall score needs all
  four components
- Insurers are not scored
- Figures are stale after 18 months and a price after 10 days
- A screen covers companies with status `LISTED`. A rule that certainly fails puts a
  company in "failed"; otherwise anything unknown that is needed puts it in "not
  judged"
- A saved shortlist stores the rules, the scorecard version and each company's
  result. Database triggers refuse to change it

For a past date, the statements are those known on that date. Prices, corporate
actions, held statements, company names and status are as recorded now.

A score orders companies by fixed rules. It has not been tested as a predictor and
is not advice.

## PDF reading

No AI is involved ([ADR 0024](adr/0024-figures-read-by-code-never-by-ai.md)). Workflow
`filings.read-pdf`, version 1, is started by the owner for one document, year end and
basis. One read may be unfinished at a time.

```mermaid
flowchart TD
  start["Owner starts a read"] --> pages["read: find the statement pages, or take the given ones"]
  pages --> own{"Each page shown to be the company's?"}
  own -->|No| nothing["NOTHING: no figure"]
  own -->|Yes| twice["Read by position and again in the file's order; section sums, earnings per share"]
  twice --> lines[("doc_read, read_line")]
  lines --> check{"check: accepted XBRL or sheet statement for this year?"}
  check -->|Yes| compared["COMPARED only"]
  check -->|No| stmt["Statement with its reading evidence"]
  stmt --> auto{"Switched on for this version and all conditions met?"}
  auto -->|No| held["HELD"]
  auto -->|Yes| ok["ACCEPTED, by CHECKS"]
```

- **Limits.** PDFBox, one page at a time with disk scratch space; 80 MB, 1,000 pages,
  10 pages per statement. Encrypted files are refused, also those that open with an
  empty password.
- **Version.** The reader version is the number in the label list (now 7) plus a hash
  of the label and layout files, so any change to them gives a new version.
- **Two columns.** For the reading by position, a page is split into a left and a right
  side when exactly one wide blank strip near its middle leaves two sides that each have
  a unit caption, the same two column dates in the same order and at least two lines of
  figures. The reading in file order takes the whole page.
- **Not read.** Scanned pages (no words) and layouts the rules do not know. At the last
  recorded check a bank's annual report gave no figure
  ([report layouts](research/report-layouts.md)).
- **Review.** Pages are shown as images drawn by the application
  ([ADR 0026](adr/0026-page-images-instead-of-inline-pdfs.md)).

### Automatic acceptance

Off unless `finance.filings.auto-accept-reader-version` names the version that read the
statement ([ADR 0025](adr/0025-automatic-acceptance-needs-independent-evidence.md)).
It accepts only a whole annual statement, never for an insurer or for pages the owner
gave, and only when:

- the reader reported no problem, both readings agree and the statement checks pass
- the previous year column agrees with an accepted statement or another file's reading
- every figure is inside a sum that holds, or equals another file's reading
- nothing else known of that year disagrees, the year is not already accepted and the
  owner has not rejected a statement of it

Held statements are judged again after later reads and imports. The evidence is stored
with the statement, and the owner can reject it.

### Accuracy

`GET /api/v1/filings/accuracy` runs the rule over stored readings with the XBRL of the
year withheld and counts wrong figures accepted, coverage and reading results. It is
computed on request and writes nothing. **No measurement has been made**, so the
accuracy of the reader is unknown.

## Interests and suggestions

Design: [RFC 0008](rfcs/0008-recommendations.md). No machine learning and no AI is used in
ranking.

```mermaid
flowchart LR
  ui["Hint, open, save, dismiss"] -->|"one transaction"| log[("interests.activity")]
  ui --> ob[("engine.outbox")]
  rs["research: shortlist saved"] --> ob
  ob -->|relay| cons["consumers"]
  cons --> log
  cons --> w[("interests.interest, state.revision")]
  w --> sync["graph sync loop"]
  tags["tags, fund list, topic file"] --> sync
  sync -->|Bolt| neo[("Neo4j")]
  neo --> rank["ranker"]
  w --> rank
  w -.->|"no graph"| java["same paths, in Java"] -.-> rank
```

### Links between topics and items

The topics (22) are a resource file, `interests/topics-1.properties`, checked at startup:
names, hint words, related pairs, fund name words and category lines. Links come only from
([ADR 0036](adr/0036-topic-links-from-people-names-categories.md)):

- for a company, `interests/company-topics.csv` (`isin,topic,basis`; **it has no rows**)
  as changed by the owner (`interests.company_topic`)
- for an open-ended Direct Growth fund, whole words in its name, or its category line

### Consumers

Both write to PostgreSQL only, so a stopped Neo4j cannot make a delivery fail.

| Consumer | Does | Why a repeat is harmless |
|---|---|---|
| `interests.learn` | Recomputes every strength from the whole activity log and raises the revision | Full recompute, in any order |
| `interests.shortlisted` | Reads the shortlist through `research.api`, adds a row for each company that passed, publishes `interests.changed` | Unique key on event ID and company; an event from before the last reset is ignored |

Writers take a lock on the `interests.state` row.

### Strength and ranking

Weights: hint 6 per topic (a new hint replaces the old), save 5, shortlist 3 shared by its
companies, open 1 (once per item per day), dismissal 3 against. An item's weight is split
between its topics, and halves every `half-life-days` (45).

- `strength = for x for / (for + against)`, 0 if nothing is for the topic
- `share = strength / sum of strengths`
- `match = sum over the item's topics of the best of (share, 0.5 x a related topic's
  share) / sqrt(number of the item's topics)`

Saved and dismissed items are left out. Equal funds are ordered by the fund ranking score,
then name; equal companies by name. At most 3 items per topic and 20 per list. The reason
is a fixed template; its counts are not decayed. No fund is suggested until every fund
group's ranking is ready. All arithmetic is `BigDecimal`. A `PathSource` says which paths
exist, in Cypher or in Java, and one ranker weighs them
([ADR 0035](adr/0035-neo4j-finds-paths-java-ranks.md)).

### Graph model and sync

```
(:Profile {id:'owner'})-[:INTERESTED_IN {weight}]->(:Topic {slug, name})
(:Topic)-[:RELATED_TO]->(:Topic)          searched in both directions
(:Company {id, name})-[:ABOUT {source, basis}]->(:Topic)
(:Fund {code, name})-[:ABOUT {source, basis}]->(:Topic)
(:SyncState {contentHash, syncedAt})
```

The graph is on only when `finance.interests.graph.enabled` is true and `NEO4J_PASSWORD`
is not blank. Companies without a tag are nodes with no link; funds without a topic are
left out. Activity is not copied. Sync is a rewrite: delete everything and create it again
in one transaction.

```mermaid
flowchart TD
  tick["Every 5 s, on its own thread"] --> due{"Revision changed, rebuild asked,<br/>graph suspect, or 10 minutes passed?"}
  due -->|No| stop["Nothing"]
  due -->|Yes| want["Build the wanted content and its SHA-256"]
  want --> same{"Graph holds it?<br/>(read back when due or suspect,<br/>else its stored hash)"}
  same -->|Yes| done["Record revision and hash"]
  same -->|No| rewrite["Rewrite in one transaction"] --> done
```

The first turn, at startup, reads the graph back. A newly added company or fund raises no
revision, so it reaches the graph at the next 10 minute check.

### Fallback

Paths come from Neo4j only if the last sync was for the current revision and the graph
still holds that hash, checked in the same read transaction. Otherwise they come from
Java, and the answer says `SIMPLE`.

| Situation | Result |
|---|---|
| Off, or no password | Java; state `OFF` |
| Connection or query fails or is too slow (2 s to connect, 5 s a query, 30 s a rewrite) | Java for 30 s before trying again; state `UNAVAILABLE` |
| Not yet synced, or changed by someone else | Java; state `BEHIND`; rewritten by the loop |
| Killed during a rewrite | The transaction rolls back and is redone |

Neo4j is not part of readiness, and its failures make nothing `DEAD` and raise no alert.
Only the failure's class name is logged.

### Measured

On made-up data ([evaluation](research/interest-evaluation.md)): Neo4j and Java paths agree
on 500 generated graphs; Neo4j killed and wiped 5 times lost no activity and was used again
after 15 to 40 s; with 5,000 items a company list takes a median 371 ms from Neo4j and
101 ms from Java, and a rebuild about 2.3 s. Learning was measured only with simulated
owners.

## AI analysis

Off by default (`finance.ai.enabled=false`). Tests use a local imitation. **Risk notes
are not working with the real service at present**, and no successful real use of
explanations or repair is recorded. Repair also uses the model; see [Repair](#repair).

The API can also send a typed interest hint (purpose `interest-hint`): the instructions,
the topic names and the text, only if the request asks, and both `finance.ai.enabled` and
`finance.interests.model-hint-enabled` are on. Lines of the reply that are not topics are
dropped, the reply is not kept, and any model failure falls back to word matching. The
website does not ask for it.

```mermaid
sequenceDiagram
  participant O as Owner
  participant M as filings or research
  participant A as ai
  participant N as NVIDIA API
  O->>M: preview
  M-->>O: exact text and its hash
  O->>M: send, with the hash
  M->>M: start a run (409 if the text changed)
  M->>A: ask
  A->>A: enabled, size, stored reply, rate and daily limits
  A->>N: one chat call over HTTPS, no redirects
  N-->>A: reply
  A-->>M: reply
  M->>M: check the reply; keep it, or discard it and fail the run
```

| | Risk notes (`filings.risk-notes`) | Explanation (`research.explain`) |
|---|---|---|
| Sent | Up to 20 picked pages of an annual report or results file, at most 58,000 characters, which must name the company on them or in the first 5 pages | One company's name, industry, figures, measures, scores and warnings |
| Kept only if | At most 10 notes, each quote a whole sentence or clause of its page, no number beyond the quote | At most 5 paragraphs, no number that was not sent with the same sign and unit |
| Stored in | `filings.report_note` | `research.explanation`, marked out of date when the figures change |

The model never sees portfolio data, rule sets or shortlists
([ADR 0027](adr/0027-report-text-sent-at-the-owners-risk.md),
[ADR 0028](adr/0028-only-confirmed-public-text-and-code-results-are-sent.md)). Nothing
reads its text back into figures or scores.

`ai` records each call in `ai.model_call` with a hash of the request, not its text, and
keeps the reply to reuse for an identical request. A limit, a 429 or a pause defers the
step without using an attempt. Five failures in a row pause calls for 15 minutes. Other
failures are retried (3 attempts) or, for a refused request, fail at once.

## Website

React with TypeScript and the uPlot chart library, built by Vite from `web-ui/`
into `src/main/resources/static/`. No Node.js process runs with the application.

| Page | Shows |
|---|---|
| Overview | Alerts, portfolio summary and history |
| For you | Hint, suggestions with their reasons, saved and hidden items, what was learned |
| Ask | A question and its answer with sources |
| Engine | Repairs to decide, failed runs and deliveries with retry, recent runs, past repairs |
| Funds | Fund search, NAV graph, Save |
| Top funds | Fund rankings; the funds left out are not listed |
| Investments | SIPs and transactions, with forms |
| Companies, and one company | The list with scores; file imports; score, measures, statements with sources, share price, documents and site collection, corporate actions, details, topics, Save |
| Shortlist | Screening rules, result, save, saved shortlists |
| Review | Held NAVs, held statements and held share prices; statements accepted by checks |
| Saved reports, under a company | PDF reads, each figure on a picture of its page |
| Accuracy, under Review | The PDF reader against XBRL |
| Explanation and risk notes, under a company | AI text, with the text to be sent shown first |

The site formats figures and does not calculate scores or portfolio figures. It has
no page for reload and backfill jobs.

## Tables

```mermaid
erDiagram
  workflow_run ||--|{ step_run : has
  step_run ||--o{ step_attempt : has
  outbox ||--o{ event_delivery : "delivered as"
  workflow_run ||--o{ repair : "repaired by"
  nav_scheme ||--o{ nav : has
  nav_file ||--o{ nav : "source of"
  nav_file ||--o{ nav_held : "source of"
  nav_held ||--o{ nav_change : "accepted as"
  sip ||--o{ txn : creates
  price_held ||--o{ price_change : "accepted as"
  company ||--|{ company_isin : has
  company ||--o| site : has
  company ||--o{ document : has
  company ||--o{ statement : has
  document ||--o{ statement : "source of"
  statement ||--o{ figure : has
  document ||--o{ doc_read : "read in"
  doc_read ||--o{ read_line : has
  reading ||--o{ reading_figure : has
  reading ||--o{ reading_page : has
  document ||--o{ report_note : "noted in"
  shortlist ||--o{ shortlist_entry : has
```

| Table | Contents |
|---|---|
| `engine.workflow_run` | Runs; unique workflow name and run key |
| `engine.step_run` | Steps, also the job queue, with the lease |
| `engine.step_attempt` | One row per attempt |
| `engine.outbox` | Events |
| `engine.event_delivery` | One row per event and consumer |
| `engine.repair` | Repairs, their evidence and the owner's decisions |
| `marketdata.read_profile` | Approved ways of reading a changed NAV file |
| `marketdata.repair_header` | Model calls and rejections per changed header |
| `marketdata.nav_file` | Each loaded file: hash, address, path, size, time |
| `marketdata.nav_scheme` | Scheme code, ISINs, name, plan, option, category |
| `marketdata.nav` | NAV by scheme and date, with source file and line |
| `marketdata.nav_held` | Held rows and the decision on each |
| `marketdata.nav_change` | Prices the owner set, with the old value |
| `marketdata.nav_coverage` | The dates history and stored files cover |
| `marketdata.followed_scheme` | Funds in the portfolio and how far back each is complete |
| `marketdata.nav_job` | Reload and backfill jobs, with their scope |
| `marketdata.price` | Share closes by ISIN and date |
| `marketdata.price_held`, `marketdata.price_change` | Held price lines; prices the owner set |
| `marketdata.corporate_action` | Splits, bonuses and other actions |
| `portfolio.sip` | SIPs |
| `portfolio.txn` | Purchases and sales, with units and their source |
| `filings.company`, `filings.company_isin` | Companies and their ISINs |
| `filings.site` | Site register |
| `filings.document` | Listed and stored documents |
| `filings.statement`, `filings.figure` | Statement revisions and their figures |
| `filings.doc_read`, `filings.read_line` | PDF reads and their lines |
| `filings.reading`, `reading_figure`, `reading_page` | Evidence kept of a reading, never changed |
| `filings.report_note` | Risk notes |
| `research.explanation` | Explanations |
| `research.rule_set` | Saved screening rules |
| `research.shortlist`, `research.shortlist_entry` | Saved shortlists |
| `ai.model_call` | Model calls and replies |
| `interests.activity` | Hints, opens, saves, dismissals, shortlisted companies |
| `interests.interest` | Strength of each topic |
| `interests.company_topic` | The owner's changes to company tags |
| `interests.state` | Revision and time of the last reset |

NAVs, prices, amounts, units and statement figures are `numeric` in the database and
`BigDecimal` in Java. `research.shortlist_entry` refers to a company by ID without a
foreign key, because the schemas are kept apart.

## Database

At startup Flyway runs once for each of the seven schemas, with scripts from
`db/migration/<module>/` and a separate history table. `engine` has three scripts,
`marketdata` nine, `filings` seven, `portfolio` two, `research` two, `ai` three and
`interests` one. Data
access uses Spring JDBC, not JPA
([ADR 0006](adr/0006-jdbc-and-flyway-per-module.md)).

Pool size 5; connection wait and connect timeout 5 s; socket timeout 30 s;
`statement_timeout` 20 s; `lock_timeout` 10 s;
`idle_in_transaction_session_timeout` 30 s. These also apply to migrations.

`scripts/backup.ps1` writes an unencrypted `pg_dump` of the database to
`data/backup/`. It does not copy the files under `data/`. `scripts/restore-check.ps1`
restores one into `finance_engine_restore` and compares row counts; it has not yet been
run against a database.

### Test database protection

```mermaid
flowchart TD
  start["Application started from the test classpath"] --> force["Set the datasource to the test database"]
  force --> check{"current_database() is finance_engine_test?"}
  check -->|No| fail["Fail before changing anything"]
  check -->|Yes| lock["Once per test JVM: take an advisory lock, drop the seven schemas"]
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
`default-src 'self'`. Portfolio values are kept out of paths, events and logs.
Downloaded and imported files are treated as untrusted: they are stored under their
hash, served as attachments, and XML is parsed without external entities. PDFs are
read within size and time limits. Report text is treated as data, not instructions,
and replies are checked in code. Nothing is sent to a language model unless AI is
switched on. Risk notes and explanations are sent only after the owner confirms the
text; repair sends lines of the public NAV file without a preview. Portfolio data is
never sent. Approving and rejecting a repair and asking a question need the login and
a CSRF token. The CSRF token is not replaced on each request.

Activity is treated like portfolio data: it is not put in events, URLs or logs, and not
sent to a model. Neo4j is reached on localhost with a password, and values go as query
parameters.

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
| `finance.marketdata.price.inbox-dir` | `data/prices/inbox` |
| `finance.marketdata.price.jump-percent` | `40` |
| `finance.marketdata.price.zone` | `Asia/Kolkata` |
| `finance.portfolio.stamp-duty-percent` | `0.005` (unconfirmed) |
| `finance.portfolio.stamp-duty-from` | `2020-07-01` (unconfirmed) |
| `finance.portfolio.unit-decimals` | `3` (unconfirmed) |
| `finance.portfolio.allotment-max-days` | `10` |
| `finance.portfolio.zone` | `Asia/Kolkata` |
| `finance.portfolio.earliest-date` | `1995-01-01` |
| `finance.filings.scrape-enabled` | `false` |
| `finance.filings.request-gap` | `10s` (not under 5s) |
| `finance.filings.max-requests-per-run` | `6` (1 to 6) |
| `finance.filings.max-bytes` | `80MB` (at most 80MB) |
| `finance.filings.user-agent-contact` | empty |
| `finance.filings.data-dir` | `data/filings` |
| `finance.filings.auto-accept-reader-version` | empty (automatic acceptance off) |
| `finance.research.stale-months` | `18` |
| `finance.research.stale-price-days` | `10` |
| `finance.ai.enabled` | `false` |
| `finance.ai.model` | `nvidia/nemotron-3.5-lightning-30b-a3b` |
| `finance.ai.api-key` | `NVIDIA_API_KEY` |
| `finance.ai.base-url` | `https://integrate.api.nvidia.com/v1` |
| `finance.ai.requests-per-minute` | `10` |
| `finance.ai.max-calls-per-day` | `100` |
| `finance.ai.max-input-chars` | `60000` |
| `finance.ai.max-output-tokens` | `4000` |
| `finance.ai.timeout` | `120s` |
| `finance.alerts.fund-fall-percent` | `10` (above 0) |
| `finance.alerts.share-fall-percent` | `20` (above 0) |
| `finance.alerts.fall-days` | `90` (at least 1) |
| `finance.alerts.nav-stale-days` | `4` |
| `finance.alerts.stuck-days` | `10` |
| `finance.interests.half-life-days` | `45` |
| `finance.interests.model-hint-enabled` | `false` |
| `finance.interests.graph.enabled` | `false` (`start.ps1` sets it when it finds Neo4j) |
| `finance.interests.graph.uri` | `bolt://127.0.0.1:7687` |
| `finance.interests.graph.password` | `NEO4J_PASSWORD`; blank leaves the graph off |

## Logging and shutdown

- Each request is logged with its method, path and status, never the query string or
  body
- Log lines for a request, a step or an event delivery carry its trace ID. A manual
  run takes the request's ID; a scheduled run gets a new one
- Logs are plain text by default. Boot's JSON format can be selected with
  `logging.structured.format.console=ecs`
- Shutdown is graceful, with a limit of 30 seconds

## Known limitations

- Computed units have not been compared with a statement
- A SIP cannot be deleted, and its fund, day and start date cannot be changed
- The history download's maximum range is not confirmed
- There is no check for implausible day-to-day changes in a NAV
- Dividend payouts, fund switches, tax and statement import are not handled
- Share prices and corporate actions are only as complete as what the owner imports
  and records
- Insurers are not read from XBRL or scored; only annual statements are handled
- A wrongly accepted statement cannot be withdrawn; only a later revision replaces
  it
- The share count from XBRL is approximate and sometimes unknown
- The PDF reader's accuracy is not measured; scanned reports, protected files and bank
  annual reports are not read
- AI risk notes are not working with the real service; explanations and repair have no
  recorded successful real use
- The repair score with the real model has not been run, and approving a repair has not
  been tried in a browser
- Repair covers only the daily NAV collection and only a changed layout or a failed
  download; an approved reading profile cannot be removed
- Ask understands a limited set of questions
- Alerts have no history and are seen only while the application runs
- The restore check has not been run against a database
- There is no request to add a single document address by hand, and no download of
  an empty figure sheet
- More than a few workers can run short of database connections (pool size 5);
  keep the default count of 2
- A download killed part way can leave a `download-*.part` file in the cache folder
- Backups are manual and not encrypted
- There are no circuit breakers or metrics beyond Actuator's defaults (the graph's 30 s
  wait after a failure is the nearest thing)
- Suggestions are measured only with simulated users; the company seed file is empty
- Neo4j is slower than the Java paths at 5,000 items
- The AI hint is available only through the API
- A saved company or fund can be unsaved only on For you
