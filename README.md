# Finance Engine

**A personal research engine for Indian mutual funds, SIPs and stocks, run by a
workflow engine built from scratch on PostgreSQL.**

[![CI](https://github.com/Parv-30/Finance-Engine/actions/workflows/ci.yml/badge.svg)](https://github.com/Parv-30/Finance-Engine/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169E1)
![React 19](https://img.shields.io/badge/React-19-61DAFB)

No workflow library and no message broker: the step queue, leases, retries, recovery
and event delivery are written here, in a modular Spring Boot application with a
React front end. Single user, one machine, and a backend portfolio project. The site
itself is titled **Parv Finance Gallery**.

> **This is not investment advice.** It is a personal research tool.

**Contents:**
[What it does](#what-it-does) ·
[Screenshots](#screenshots) ·
[Architecture](#architecture) ·
[Inside the engine](#inside-the-engine) ·
[Engineering highlights](#engineering-highlights) ·
[Quick start](#quick-start) ·
[Honest limits](#honest-limits) ·
[Documentation](#documentation)

## What it does

| Area | What you get |
|---|---|
| **Funds and SIPs** | Daily NAV download with checks, SIP and transaction tracking, value, gain and XIRR |
| **Top funds** | Direct Growth funds ranked within their category on five years of prices |
| **Companies** | Figures from XBRL, typed sheets or saved PDF reports, with review, scores and shortlists |
| **For you** | Companies and funds that match topics you choose and what you open, save and dismiss, each with its reason |
| **Ask** | Plain questions answered from stored data with numbered sources, by code, with no AI |
| **Alerts** | What needs attention and which holdings have fallen, worked out on request |
| **Self-repair** | When the price file changes layout, a fix is worked out, tested against stored prices and held for approval |
| **AI (optional)** | Risk notes and plain-words explanations, off by default; [risk notes do not work at present](#honest-limits) |

## Screenshots

All names and figures in these pictures are **made up**.

**For you**: companies and funds that match your interests, each with the path that explains why.

<p align="center">
  <img src="docs/images/for-you.png" alt="For you page with topic chips, matching companies and the path from an interest to a company" width="760">
</p>

**Overview**: alerts, value against money invested, and a row per fund.

<p align="center">
  <img src="docs/images/overview.png" alt="Overview page with alerts, portfolio value, XIRR and a value against invested graph" width="760">
</p>

**Self-repair**: the price file changed, and the proposed fix waits for approval.

<p align="center">
  <img src="docs/images/repair.png" alt="Engine page showing a proposed repair with stored and newly read prices and passed checks" width="760">
</p>

**Ask**: every line of an answer carries its source.

<p align="center">
  <img src="docs/images/ask.png" alt="Ask page answering how investments are doing, with numbered sources" width="760">
</p>

**Top funds**

<p align="center">
  <img src="docs/images/top-funds.png" alt="Fund ranking with score, returns, worst fall and completeness" width="760">
</p>

**Companies**

<p align="center">
  <img src="docs/images/companies.png" alt="Company list with scores and the file import buttons" width="760">
</p>

## Architecture

One application, split into modules that each own a database schema. A module reaches
another only through its Java `api` package or through events. Tests fail the build
when that rule is broken.

```mermaid
flowchart TB
  ui["React site, curl, scripts"] --> web["web<br/>REST API, owns no data"]

  web --> portfolio["portfolio<br/>SIPs, units, XIRR"]
  web --> research["research<br/>rankings, scores, shortlists"]
  web --> filings["filings<br/>companies, documents, statements"]
  web --> marketdata["marketdata<br/>NAVs, share prices, held rows"]
  web --> engine["engine<br/>runs, step queue, outbox, repair"]
  web --> interests["interests<br/>topics, activity, suggestions"]

  interests --> research
  interests --> filings
  interests --> marketdata
  interests --> ai
  interests -.->|"optional copy"| neo[("Neo4j")]

  portfolio --> marketdata
  research --> marketdata
  research --> filings
  marketdata --> ai["ai<br/>model client, off by default"]
  filings --> ai
  research --> ai

  portfolio --- s1[("schema portfolio")]
  research --- s2[("schema research")]
  filings --- s3[("schema filings")]
  marketdata --- s4[("schema marketdata")]
  engine --- s5[("schema engine")]
  ai --- s6[("schema ai")]
  interests --- s7[("schema interests")]
```

The business modules also depend on `engine.api`, to register their workflows and
event consumers. `engine` itself depends on no module. Those arrows are left out to
keep the picture readable; the [full rules](docs/architecture.md#allowed-dependencies)
are in the architecture notes.

## Inside the engine

### The life of a step

```mermaid
stateDiagram-v2
  [*] --> READY
  READY --> RUNNING: claimed under a new lease
  RUNNING --> SUCCEEDED: completed by the lease holder
  RUNNING --> READY: retry after backoff
  RUNNING --> READY: deferred, no attempt used
  RUNNING --> READY: lease expired
  RUNNING --> DEAD: permanent error or no attempts left
  DEAD --> READY: retried by the owner or by repair
  SUCCEEDED --> [*]
```

A `DEAD` step is the engine's dead letter: its run is marked `FAILED`, and an event is
written in the same transaction, so a step is never dead without the system knowing.

### Claim, run, complete

```mermaid
sequenceDiagram
  participant W as Worker
  participant DB as PostgreSQL
  participant H as Step handler
  W->>DB: claim the oldest due step with FOR UPDATE SKIP LOCKED
  W->>DB: set lease token and expiry, record the attempt
  W->>H: run on a virtual thread
  loop while the handler runs
    W->>DB: heartbeat, only if the token still matches
  end
  H-->>W: result
  W->>DB: one transaction, mark done where the token matches
  Note over W,DB: writes, events and the next step commit together
  Note over W,DB: a stale worker matches no row and changes nothing
```

Steps run **at least once**; only the current lease holder can record an outcome
([ADR 0008](docs/adr/0008-at-least-once-steps-fenced-completion.md)).

### Self-repair

```mermaid
sequenceDiagram
  participant E as engine
  participant M as marketdata
  participant AI as Model, optional
  participant O as Owner
  E->>E: a load step of the daily download goes DEAD
  E->>E: event engine.step-dead starts the workflow engine.repair
  E->>M: examine the saved file
  alt publisher column names still present
    M->>M: propose a reading profile by code
  else unknown headings and AI is on
    M->>AI: header line and three rows of the public file
    AI-->>M: which column is which
  end
  M->>M: test the profile against stored prices
  M-->>E: proposed, or not repairable with a reason
  E-->>O: sample prices and check results
  O->>E: approve or reject
  E->>M: on approval, store the profile
  E->>E: retry the failed run, same transaction
```

The repair is **data, not code**: a separator, a date format and column positions. It
changes no code, check, address or stored figure, and nothing happens without approval
([ADR 0030](docs/adr/0030-repair-is-data-checked-by-code-and-approved.md)). A failed
download is simply retried once, an hour later.

### From source to figure

```mermaid
flowchart LR
  amfi["AMFI NAV files"] -->|"daily workflow"| navcheck{"Row checks"}
  csv["Share price CSV"] -->|"import"| pricecheck{"Line checks"}
  reports["XBRL, sheets, PDF reports"] -->|"readers"| stcheck{"Statement checks"}

  navcheck -->|"pass"| nav["Stored NAVs"]
  navcheck -->|"doubt"| held["Held for the owner"]
  pricecheck -->|"pass"| price["Stored prices"]
  pricecheck -->|"doubt"| held
  stcheck -->|"pass"| st["Accepted statements"]
  stcheck -->|"doubt, or read from a PDF"| held
  held -->|"owner accepts"| nav
  held -->|"owner accepts"| price
  held -->|"owner accepts"| st

  nav --> xirr["Units, value, XIRR"]
  nav --> rank["Fund rankings"]
  price --> score["Company scores and shortlists"]
  st --> score
```

Every financial number and ranking is calculated by code. AI never supplies a figure.

## Suggestions and the graph projection

PostgreSQL is the source of truth. Neo4j is **optional**: it holds a copy of topics,
companies, funds and their links, which a sync loop rewrites whole whenever it differs.
Neo4j finds the paths and Java ranks them; with Neo4j off, the same paths are found in
Java.

```mermaid
flowchart LR
  act["Hint, open, save, dismiss"] -->|"one transaction with its event"| pg[("PostgreSQL<br/>interests schema")]
  short["Shortlist saved"] -->|"event"| pg
  pg -->|"relay consumers"| learn["Strengths recomputed,<br/>revision raised"]
  learn --> pg
  pg --> sync["Sync loop, every 5 s"]
  sync -->|"rewrite in one transaction"| neo[("Neo4j")]
  neo -->|"paths, if in sync"| rank["Java ranker"]
  pg -.->|"Neo4j off, behind or failing"| java["Same paths in Java"] -.-> rank
  pg -->|"strengths"| rank
```

No machine learning is involved: "learns" means a weighted sum that halves every 45 days.
A company is linked to a topic only by a tag you or the seed file give it, a fund only by
its name or category.

Measured with made-up data ([evaluation](docs/research/interest-evaluation.md)):

| Measure | Result |
|---|---|
| Learning, **simulated** owners: liked items among ten places after 50 actions | 0.37 learned, 0.15 hint only, 0.13 random (held-out seeds: 0.36, 0.16, 0.14) |
| The same after 10 actions | Barely ahead of the hint alone: 0.35 against 0.30 (held-out: 0.35 against 0.31) |
| Neo4j paths against Java paths, 500 generated graphs | 0 graphs differ |
| Neo4j killed and its graph deleted, 5 times | No activity rows lost; graph used again after 15 to 40 s |
| Company suggestions at 5,000 items, median | Java 101 ms, Neo4j 371 ms: **Neo4j is slower** |

## Engineering highlights

| Concern | How it is handled |
|---|---|
| **Queue without a broker** | `step_run` rows are the queue, claimed with `FOR UPDATE ... SKIP LOCKED` |
| **Crashed or slow workers** | 30 s lease with a 10 s heartbeat; expired leases are recovered; completion is fenced by a lease token |
| **Retries** | Exponential backoff with a cap, per-step timeouts, permanent errors fail at once, deferrals use no attempt |
| **Reliable events** | Outbox written in the causing transaction; one delivery per consumer, committed with the consumer's writes; dead after 5 attempts |
| **Module boundaries** | ArchUnit rules plus a scan of SQL for another module's schema (a guard against mistakes, not a security control) |
| **Protecting good data** | A differing price or a large jump in a fund price is held for review; replaced values are recorded; database triggers refuse changes to recorded statements and to the change history of SIPs and transactions |
| **Repeated requests** | An optional `Idempotency-Key` stops a resent SIP or transaction being added twice |
| **Money** | `BigDecimal` and `numeric` throughout; XIRR solved by bisection |
| **Traceability** | Figures keep their source document and page, or XBRL tag; trace IDs follow requests, runs and events |
| **Security** | Listens on `127.0.0.1` only, single-user login, CSRF protection, `default-src 'self'`, secrets in `.env` |
| **AI containment** | One interface, off by default, portfolio data never sent, replies checked by code |
| **Graph projection** | Rebuilt from PostgreSQL, drift checked by hash every 10 minutes, Java fallback, optional server |

**Tests** (as of 2027-01-01):

| Suite | Tests | Run with |
|---|---|---|
| Unit and module boundary | 2,397 | `.\mvnw.cmd test` |
| Database, against real PostgreSQL | 765 | `.\mvnw.cmd verify` |
| Website | 227 | `npm --prefix web-ui test` |

The kill tests start the application in a child process, destroy it part way through a
run, restart it and check the result. The database tests refuse to run against any
database but `finance_engine_test`. No Neo4j server is needed for these suites; the graph
tests run only when `NEO4J_TEST_URI` is set, which CI does in a separate job.

## Quick start

You need JDK 21, PostgreSQL 17 on `localhost:5432`, and Node.js 24 or later. Docker is
not needed. Neo4j 5.26 Community is optional and only for the
[graph](docs/user-guide.md#neo4j-optional); everything works without it.

**1. Create the databases.** Run `psql -U postgres -h localhost`, then:

```sql
CREATE ROLE finance LOGIN;
\password finance
CREATE DATABASE finance_engine OWNER finance;
CREATE DATABASE finance_engine_test OWNER finance;
REVOKE CONNECT ON DATABASE finance_engine, finance_engine_test FROM PUBLIC;
```

**2. Configure.** In the project root:

```powershell
Copy-Item .env.example .env
notepad .env    # set DB_PASSWORD and APP_PASSWORD, no quotes
```

> **Starting the application downloads from the publisher (AMFI).** The daily NAV
> download is on by default, and permission for it is not clear. Read the
> [publisher terms](docs/user-guide.md#publisher-terms-an-accepted-risk-not-a-permission)
> first. To switch it off, add `finance.marketdata.nav.schedule-enabled=false` to
> `.env`.

**3. Build and run.**

```powershell
npm --prefix web-ui ci
npm --prefix web-ui run build
.\mvnw.cmd spring-boot:run
```

After `npm ci`, `.\scripts\start.ps1` does the last two steps in one, and starts a local
Neo4j first if you have one ([user guide](docs/user-guide.md#starting-with-one-command)).

Open <http://127.0.0.1:8090/> and sign in as `owner` with your `APP_PASSWORD`.

Test runs drop and recreate the schemas in `finance_engine_test`. For ports, scripts,
backups and every page, see the [user guide](docs/user-guide.md).

## Honest limits

| Limit | Detail |
|---|---|
| **Not investment advice** | Scores and rankings order things by fixed rules. They predict nothing |
| **AI risk notes not working** | They fail with the real model service at present; no successful real use of explanations is recorded |
| **Real-model repair score not run** | Tests use a scripted stand-in for the model. Approving a repair has not been tried in a browser |
| **Accuracy not measured** | Neither the PDF reader nor the reading of result files. Automatic acceptance of PDF readings is off |
| **Bank annual reports unread** | None was read at the last check. Scanned and protected PDFs are not read either |
| **SIP units unconfirmed** | Not compared with a real account statement. Check before relying on them |
| **Publisher permission** | Automated NAV downloads have no clear permission; the owner accepts that risk for their own use |
| **Suggestions measured only by simulation** | Simulated users whose taste is made of the same topics the ranker uses. Nothing shows a real person would like the list |
| **Company topics start empty** | The seed file has no rows, so a company is suggested only after you tag it |
| **Neo4j earns little here** | Slower than Java at 5,000 items; it is an optional projection, not a need |

The full list of what has and has not been checked is in the
[user guide](docs/user-guide.md#status).

## Documentation

| Document | Contents |
|---|---|
| [User guide](docs/user-guide.md) | Setup, every page, funds, companies, backfill, backup, publisher terms |
| [Architecture](docs/architecture.md) | Modules, engine contracts, tables, settings, more diagrams |
| [API reference](docs/api.md) | REST requests and errors |
| [Design](docs/design.md) and [plan](docs/plan.md) | Goal of the project, phases and acceptance criteria |
| [RFCs](docs/rfcs/) and [decision records](docs/adr/) | Why it is built this way |
| [Suggestion evaluation](docs/research/interest-evaluation.md) and [Neo4j check](docs/research/neo4j-check.md) | What was measured, and how |
| [Changelog](CHANGELOG.md) | What changed |
