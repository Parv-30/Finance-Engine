# 0003: SIP tracking and first graphs

Status: approved

## Context
Phase 1 built the engine and daily NAV collection, and its first real run succeeded
on 2026-12-23. Every collected NAV is kept, conflicting or changed values are held,
and `marketdata.nav-updated` events collect in `engine.outbox` with nothing reading
them. There is no portfolio data and no web page.

Phase 2 (`docs/plan.md`) adds SIP tracking and the first graphs. It is accepted when
value and XIRR match a hand-worked example and the NAV and SIP graphs are shown.
RFC 0002 also left it the outbox relay and consumers, loading past NAVs, deciding
held rows and reloading stored files. RFC 0001 left it the login review and the site.

Constraints: little RAM, no Docker, one application, port 8090.

**Publisher terms.** RFC 0002 records that the terms forbid storing "any significant
portion" of the publisher's site, and that no permission has been obtained. On
2026-12-23 the owner first accepted that risk for daily NAVs, and then also for
**loading past NAVs**, without waiting for permission, within these limits: held
funds only, from the first SIP date, one request every 2 minutes (ADR 0021). This is
an accepted risk, not a permission. No other source is added.

**Terms read again (task 2.15), 2026-12-24**, at
`https://www.amfiindia.com/terms-of-use`. The page is readable. It still prohibits to
"store electronically any significant portion" of the site's content and allows personal,
non-commercial use and display. It names no clause on bots or bulk download, never
mentions NAV and shows no update date. No change from what RFC 0002 recorded.

**Unverified:** the history report's maximum range; the stamp duty rate and the unit
rounding used below.

## Goals
- The owner records SIPs and transactions and sees, per fund and in total, amount
  invested, current value, gain and XIRR
- Graphs: NAV history of a fund; portfolio value against amount invested
- Outbox events reach their consumers, with each database effect applied once
- The owner can accept or reject a held NAV, and reload stored files
- Past NAVs of held funds are loaded from the first SIP date
- The calculations are proved by a hand-worked example that needs no download

## Non-goals
- Overlap between funds, benchmarks, risk, expense ratios (they need new sources)
- Tax, capital gains, goals, asset mix, rebalancing
- Dividend payouts (IDCW) as cash flows, fund switches, statement (CAS) import
- Stocks, shortlists, AI calls, alerts, an engine page on the site
- TLS, remote access, more than one user
- A new service, Docker

## Design

### Shape
```
NAV load step ──> engine.outbox ──relay──> engine.event_delivery (one per consumer)
                                              │
                    portfolio: create due installments, allot units
                    marketdata: start the next run of a backfill or reload

browser ──> React site (static files) ──> /api/v1 ──> web ──> portfolio.api, marketdata.api
```

`portfolio` uses `marketdata.api` and `engine.api`, which the dependency table already
allows. No module reads another's schema.

### Portfolio model
Schema `portfolio`, migration `V1__portfolio.sql`.

| Table | Columns | Keys |
|---|---|---|
| `sip` | id uuid, scheme_code int, amount numeric, day_of_month int (1 to 31), start_date, end_date null, created_at | pk id |
| `txn` | id uuid, sip_id null, due_date null, scheme_code, kind (`BUY`, `SELL`), trade_date, amount numeric, status (`PENDING`, `ALLOTTED`, `SKIPPED`), units numeric null, units_source (`ENTERED`, `NAV`) null, nav numeric null, nav_date null, created_at, updated_at | pk id; unique (sip_id, due_date) |

- A SIP creates one `BUY` for each month up to today: on `day_of_month`, or the last
  day of a shorter month. That day is the row's `due_date`, which never changes, so
  correcting `trade_date` does not bring the month back. Existing rows are never
  recreated or changed by this.
- Changing the amount or date of a row with `NAV`-sourced units works them out again.
- A debit that did not happen is marked `SKIPPED`, not deleted, so it does not return.
- Lump sums and redemptions are `txn` rows without a `sip_id`. For a `SELL`, `amount`
  is the money received and the units must be entered.
- **Units from the statement win.** The owner may type units at any time
  (`ENTERED`); they are never recalculated.
- Otherwise units are worked out from the NAV (`NAV`):
  `units = (amount - stamp duty) / nav`, stamp duty being
  `amount * stamp-duty-percent / 100` rounded to 2 places, units to
  `unit-decimals` places, both `HALF_UP`.

| Setting (`finance.portfolio`) | Default | Note |
|---|---|---|
| `stamp-duty-percent` | 0.005 | from `stamp-duty-from`; owner verifies |
| `stamp-duty-from` | 2020-07-01 | owner verifies |
| `unit-decimals` | 3 | owner verifies against a statement |
| `allotment-max-days` | 10 | longest gap between trade date and NAV date |
| `zone` | Asia/Kolkata | decides today |

**Which NAV.** The first stored NAV dated on or after `trade_date`, and only if it is
certainly the first: the scheme's history is complete from `trade_date`, the NAV date
is not after `covered_through`, it is at most `allotment-max-days` later, and no
date in between has conflicting prices held with none stored. A date from `trade_date`
up to that NAV for which an unreadable or zero-after-price row of the fund is held also
blocks, while a held row that cannot be tied to a fund and a date does not. Otherwise the row stays `PENDING`
and counts in neither invested nor value; the pending total is shown. A wrong number
is never guessed. The fund's real allotment date can differ (cut-off times, late
debits), which is why entered units win.

### Calculations
Pure code in `portfolio.internal.calc`, `BigDecimal` only, `MathContext.DECIMAL128`.

- invested = sum of allotted `BUY` amounts; withdrawn = sum of allotted `SELL` amounts
- units held = bought minus sold; value = units held times latest NAV, 2 places
- gain = value + withdrawn - invested
- **XIRR**: the yearly rate `r` with `sum(cf_i / (1+r)^(days_i/365)) = 0`, as Excel
  defines it. Buys are negative, sells positive, and each fund's value is a positive
  flow on its latest NAV date, or on its latest trade date if that is later, so that no
  unit is valued before it was bought (so funds may have different NAV dates).
- To avoid `double`, solve for the daily factor `q = (1+r)^(1/365)`: then
  `F(q) = sum(cf_i * q^(D - days_i)) = 0` needs only whole powers
  (`BigDecimal.pow`). Bisection on `q` in [0.98, 1.01] until the interval is below
  1e-15; `r = q^365 - 1`, shown as a percentage with 2 places.
- No XIRR (null) when the flows do not change sign, all fall on one day, or `F` has
  the same sign at both ends. It is marked "short period" under 365 days.
  It is also null when more than one rate fits within the searched range, as buys mixed
  with sells can allow, rather than picking one.

**Hand-worked example** (stamp duty set to 0). This is the acceptance case.

| Date | Flow | NAV | Units |
|---|---|---|---|
| 2021-01-01 | buy 10,000 | 100.0000 | 100.000 |
| 2022-01-01 | buy 10,000 | 125.0000 | 80.000 |
| 2023-01-01 | value | 124.8000 | 180.000 held |

Value 22,464.00; invested 20,000; gain 2,464.00; XIRR **8.00%**, because
10,000 x 1.08^2 + 10,000 x 1.08 = 11,664 + 10,800 = 22,464 (both gaps are 365 days).

Stamp duty case: 10,000 at NAV 125 gives duty 0.50 and 9,999.50 / 125 = 79.996 units.

### Events (ADR 0016)
`EventHandler` and `Event` from RFC 0001 are adopted. One method is added for changes
made outside a step:

```java
public interface EventPublisher {
    /** Writes to the outbox inside the caller's transaction; fails if there is none. */
    void publish(NewEvent event);
}
```

`V2__events.sql`, schema `engine`:

| Table | Columns | Keys |
|---|---|---|
| `event_delivery` | event_id, consumer, status (`PENDING`, `DONE`, `DEAD`), attempts, available_at, last_error, finished_at | pk (event_id, consumer); index (status, available_at); fk event_id to outbox |

It replaces RFC 0001's `processed_event`; `outbox.dead_at` stays unused. The same
migration adds the missing index on `step_attempt(step_run_id)`, and one on
`outbox(occurred_at)` for unpublished rows.

One relay thread, inside the application:
1. **Fan out**, one transaction: lock unpublished outbox rows (`SKIP LOCKED`, at most
   100), add a `PENDING` delivery for each registered consumer of that type and
   version, set `published_at`.
2. **Deliver**, one transaction each: lock a due delivery, call the handler under the
   event's trace ID, mark it `DONE`. The handler's writes are in this transaction, so
   they happen exactly once.
3. On an exception everything rolls back; a second transaction adds an attempt and
   sets the next time (10s, times 3, at most 1h). After `max-attempts` it is `DEAD`.
   Only the exception type is stored, as messages may hold private values.

Handlers must be short (database work only, no network), must not depend on order,
and must be safe to run for an old event. Settings: `finance.engine.relay.enabled`
(true; false in tests), `poll` (1s), `max-attempts` (5). A consumer added after an
event was fanned out does not receive it. So events written since phase 1, if no
consumer is registered at the first start, are only marked published; the next event
heals this.

| Event, version 1 | Written by | Payload | Consumers |
|---|---|---|---|
| `marketdata.nav-updated` (exists) | NAV and reload load steps | as RFC 0002; `source` is the file's | `portfolio.allot` |
| `marketdata.nav-corrected` | accepting a held row | `{"schemeCode","navDate","oldNav","newNav"}`, `oldNav` null if none | `portfolio.reallot` |
| `marketdata.nav-job-advanced` | a backfill or reload step | `{"jobId","sequence"}` | `marketdata.nav-job` |
| `marketdata.nav-job-finished` | the last step of a job | `{"jobId","kind"}` | `portfolio.allot-after-job` |

The portfolio handlers ignore the payload: they create due installments, allot every
`PENDING` row that now qualifies, and recalculate `NAV`-sourced rows whose stored NAV
differs from the one recorded. So a missed or repeated event heals on the next one.
The same code runs when a SIP or transaction is saved.

### NAV read interface
In `marketdata.api`:

```java
public interface NavHistory {
    List<Scheme> search(String text, int limit);                 // name, code or ISIN; limit 1..50
    Optional<Scheme> scheme(int schemeCode);
    Optional<NavPoint> latest(int schemeCode);
    List<NavPoint> series(int schemeCode, LocalDate from, LocalDate to);   // by date
    Optional<NavPoint> allotmentNav(int schemeCode, LocalDate tradeDate, int maxDays);
    void follow(int schemeCode);                                 // joins the caller's transaction
}
public record Scheme(int schemeCode, String name, String plan, String option, String isinGrowth) {}
public record NavPoint(LocalDate date, BigDecimal nav) {}
```

`portfolio` calls `follow` when a fund is first recorded.

**What "complete" means.** `V3` adds `full_from` to `nav_coverage` (every scheme is
complete from `full_from` to `covered_through`) and `followed_scheme(scheme_code,
history_from null)`. A followed scheme is complete from `history_from`, or from
`full_from` when that is null. For the existing coverage row `full_from` is set to
`covered_through`, which claims no more than is known; a new row takes the start of
the first range loaded. The history fetch output gains the range start.

### Held rows: accept or reject (ADR 0017)
`V4` adds `resolution` (`ACCEPTED`, `REJECTED`, null) and `resolved_at` to `nav_held`,
and `nav_change(id, scheme_code, nav_date, old_nav null, new_nav, held_id,
changed_at)`.

- **Accept** is allowed for a row that differs from a stored price or is in a
  conflict, with a NAV above zero. The row is read again with its file's layout. In
  one transaction: insert or replace the price (and its file and line), add
  `nav_change`, mark this row `ACCEPTED` and other open conflict rows for the key
  `REJECTED`, publish `nav-corrected`.
- **Reject** marks the row and changes no price. A conflicting key with every row
  rejected still has no price; one can be accepted later.
- A decided row cannot be decided again, except that a rejected one may be accepted.
- A later load ignores a value that `nav_change` shows as replaced, so a reload does
  not hold the old value again.
- Loaders still never overwrite a price. Only this action does.

### Backfill and reload jobs
The engine has linear workflows, so a long job is a chain of short runs: each run does
one file or one range, and its last step writes `nav-job-advanced`, whose consumer
starts the next run (run key `job-<id>-<sequence>`). `V5` adds `nav_job(id, kind,
status, target_from, cursor, scheme_codes, sequence, created_at, last_fetch_at)`,
`nav_file.followed_only` (a reload of such a file stores followed funds only) and
`nav_coverage.files_from` (the stored files cover every date from here; initially
`full_from`). At most one unfinished job, of either kind: a backfill ends by starting a
reload, and a reload beside it would not see all its files. A failed run stops
the chain; retrying that run resumes it. A job can be cancelled.

**Reload** (`marketdata.nav-reload`): each run loads one stored file again, oldest
first, with the normal checks, so zeros are judged with all prices present and newly
followed funds are filled in. It does not move coverage. At the end it sets
`history_from` of the funds followed when it began to `files_from` (below).

**Backfill** (`marketdata.nav-backfill`, task 2.15): fetch and load one range of at
most 31 days, walking backwards from `files_from` to `target_from`. The owner starts
it; `backfill-enabled` (default true) is the off switch. `target_from` is the start
date of the earliest SIP, which `web` reads from `portfolio.api`; it cannot be set
further back. With no SIP the request gets 409. An earlier SIP added later needs
another backfill.

- **Only followed schemes are stored** (ADR 0019); the raw file is kept whole. Checks
  and the held limit apply to the whole file. The first load of a file marks it
  `followed_only`.
- Each range is 31 days ending the day before `files_from`, or starting at
  `target_from` if that is later; the last may so reach into what is already covered.
- A successful range sets `files_from`. It does not move `history_from`: only the
  closing reload does, after zeros have been judged.
- At least `backfill-gap` (default 2 minutes) between requests; the fetch step defers
  itself until then. The online check asks the history host.
- A backfill request follows no redirect. A refusal (any 3xx or 4xx status, or 503)
  cancels the job and fails the run at once; no retry asks again. Other failures are
  retried with backoff first.
- A `backfill-gap` under 2 minutes stops startup, unless the history address is on this
  computer.
- When the last range is loaded, the job starts a reload job, so zero NAVs are judged
  again (RFC 0002, "Zero NAVs").
- A backfill needs a range of history already collected by the daily run.

There is one request for each month since the first SIP. Five years would be about 60
requests of an estimated 15 to 20 MB each, about 2 hours. The figures are
extrapolated from one 3-day request. Stored rows stay small: about 1,250 per fund.

### HTTP interface
Additions to version 1. All need the login; `POST`, `PUT` and `DELETE` need the CSRF
token. Decimals are JSON **strings**; the site formats them and calculates nothing.
Fund codes are query parameters or body fields, never path parts, because paths are
logged.

| Request | Result |
|---|---|
| `GET /api/v1/marketdata/schemes?q=&limit=20` | matching funds; `q` 2 to 100 characters |
| `GET /api/v1/marketdata/navs?scheme=&from=&to=` | NAV points |
| `POST /api/v1/marketdata/navs/held/{id}/accept`, `.../reject` | 204; 404; 409 if not allowed |
| `GET /api/v1/marketdata/navs/held?limit=` (exists) | gains `id`, `resolution`, `acceptable`; open rows first |
| `POST /api/v1/marketdata/nav-jobs` `{"kind":"RELOAD"}` or `{"kind":"BACKFILL"}` | 202 `{"jobId"}`; 409 if one is running, backfill is off, there is no SIP or no history yet |
| `GET /api/v1/marketdata/nav-jobs`, `POST .../nav-jobs/{id}/cancel` | progress; 202 |
| `GET /api/v1/events/dead?limit=50`, `POST /api/v1/events/dead/{eventId}/{consumer}/retry` | dead deliveries; 202; 404 |
| `GET`, `POST /api/v1/portfolio/sips`; `PUT /api/v1/portfolio/sips/{id}` | SIPs; amount or end date changes apply from today |
| `GET`, `POST /api/v1/portfolio/transactions`; `PUT`, `DELETE .../{id}` | `PUT` sets units, amount, date or `SKIPPED`; `DELETE` only rows without a SIP |
| `GET /api/v1/portfolio/summary` | per fund and total: invested, withdrawn, units, value, gain, XIRR, NAV date, pending amount |
| `GET /api/v1/portfolio/history` | per date: invested, value |

Validation: amounts positive with at most 2 places and below 1,000,000,000; units
positive with at most 4; no future trade date; the fund must exist; a sell may not
exceed the units held on its date (409).

The history series has one point per date on which any held fund has a NAV, each fund
valued at its latest NAV not after that date. It starts only where every fund then
held has such a NAV no more than `allotment-max-days` old, so missing history shows as
a shorter graph, not a wrong one.

### Site (ADR 0018)
The look and layout are designed together with the owner, who wants a very neat,
good interface, **before any site task starts** (task 2.10a). The pages below say what
must be shown, not how it looks. Backend work does not wait for the design.

React with TypeScript, built by Vite from `web-ui/` into
`src/main/resources/static/` (ignored by Git) and served by the application on 8090.
`npm run build` is run by hand; `mvn verify` does not need Node.js. No Node process
runs while the application does. Dependencies are kept to React, one chart library
and the build tools; versions are locked.

| Page | Shows |
|---|---|
| Home | totals, per-fund table, value against invested graph, pending rows |
| Fund | search, NAV graph, data date |
| Transactions | SIPs and transactions, forms to add and correct |
| Held NAVs | held rows with accept and reject |

Login stays HTTP Basic (ADR 0007): the browser asks once, and the site reads the CSRF
cookie. A `Content-Security-Policy` of `default-src 'self'` is added, relaxed only as
far as the chart library proves to need.

### Backup
Portfolio entries cannot be downloaded again. `scripts/backup.ps1` runs `pg_dump` of
`finance_engine` into `data/backup/` (ignored by Git), asking for the password. The
file holds private data and is not encrypted.

## Alternatives
- **No relay; compute portfolio figures on every read:** less code. Units would change
  with later data, entered units still need storage, and the relay is a stated part of
  the engine.
- **`processed_event` with retry state on the outbox row:** one failing consumer would
  delay the others.
- **A message broker:** another process and more memory; excluded.
- **XIRR with `double` or a finance library:** shorter, but breaks the money rule.
- **Value and XIRR only from entered units, no NAV allotment:** simplest, but every
  monthly debit would have to be typed.
- **Import the consolidated account statement:** most accurate, but PDF parsing is a
  task of its own; possible later.
- **Store past NAVs for every fund:** an estimated 11 million rows and well over 1 GB
  for five years, for funds nobody looks at.
- **A third-party NAV API for past values:** could mean one small request per held
  fund, but it is another party whose terms and accuracy have not been checked.
- **One long backfill step:** would outlive the step timeout and restart from nothing.
- **Server-rendered pages:** no Node, but the project's stack is React.

## Trade-offs
- Funds not held have no history before daily collection began, and held funds none
  before the first SIP.
- Past NAVs are downloaded without the publisher's permission, at the owner's risk.
- A new fund has no old NAVs until a reload.
- Computed units may differ slightly from the statement until entered.
- XIRR is left blank when more than one rate fits within the searched range.
- The site is not built or tested by `mvn verify`.
- A chain of runs stops on a failure and waits for the owner.

## Failure modes

| Failure | Result |
|---|---|
| Killed while delivering an event | transaction rolls back, delivered again |
| Handler keeps failing | `DEAD` delivery, others continue; owner retries |
| NAV missing or history incomplete | row stays `PENDING`, shown as such |
| Price corrected | `NAV`-sourced units recalculated; entered units kept |
| Accept on an unreadable or zero row | 409, nothing changes |
| Backfill run fails or laptop sleeps | chain stops or waits; retry resumes |
| Publisher refuses bulk requests | job cancelled; switch backfill off; nothing stored is lost |
| Disk full | fetch fails and retries |
| Site not built | `/` gives 404; the API works |

## Security
- Portfolio values appear only in the `portfolio` schema, API bodies and the site.
  Never in events, workflow input or output, paths, logs or stored errors.
- No portfolio data goes to a model. The followed-fund list and `nav_job` reveal
  holdings and must never be sent to one either (to be enforced in phase 5).
- Same login and CSRF rules; the site loads nothing from other hosts.
- Inputs validated as above; SQL parameters bound, search wildcards escaped.
- Real amounts are never used in tests, fixtures or commits.

## Testing
No test uses a real site; fixtures are made up.

- Calculations: the hand-worked example, stamp duty, month ends, sells, no-XIRR
  cases, a negative return
- Relay: two consumers, one failing; backoff and `DEAD` with a fixed `Clock`; rollback
  leaves no effect; a kill test during delivery
- Allotment: holiday, incomplete history, NAV beyond coverage, open conflict, gap
  over the limit, later correction, entered units untouched, repeated events
- Held rows: each reason, both decisions, repeat, reload after a correction
- Jobs: chain to the end, kill in the middle, one job of each kind, cancel; backfill
  against a local server stores only followed funds
- API: authentication, CSRF, validation; logs contain no amounts
- Site: type check and build; a manual check of the four pages

## Rollout
Tasks 2.1 to 2.16 in `docs/plan.md`. Migrations only add tables, columns and indexes,
so phase 1 data is kept. The current Node.js LTS is installed before task 2.10. A
backup is taken before real data is entered. The backfill can run as soon as the
portfolio API and task 2.15 are done, without waiting for the site. The phase is
accepted when the example matches in a test and through the site, both graphs show,
past NAVs of the held funds are loaded, and one real fund's units are checked against
its statement.

## Open questions
Decided by the owner on 2026-12-23:

- Past NAVs are loaded in phase 2, without waiting for the publisher's permission.
  The owner accepts the terms risk; held funds only, from the first SIP date, one
  request every 2 minutes (ADR 0021).
- Accepting a held row may replace a stored NAV, one row at a time, with the old value
  recorded.
- Transactions come from SIP plans that create monthly rows, corrected with units from
  the statement.
- Stamp duty 0.005% and 3 unit decimals are settings, checked against a real statement
  in task 2.16.
- Fund overlap and benchmark graphs are deferred.
- The current Node.js LTS is used to build the site.
- The site's look and layout are designed together with the owner before any site task
  starts.

None open.

Amendment 2026-12-24 (XIRR dates; chosen on the owner's instruction to decide): in the XIRR
cash flows a purchase is dated by the date of the NAV it was allotted at, not by its due
date. A purchase with no allotment keeps its current treatment.

Amendment (financial correctness backlog, C5), recorded 2026-12-31: at the end of a
reload, `history_from` of a followed fund is no longer simply set to `files_from`. It
is set only as far back as that fund's own stored prices run with no break longer than
7 days, and an earlier mark is never moved forward. A file that was cut short or left
the fund out is therefore not taken as its history. Breaks of 7 days or less are not
detected, and funds that are not followed are not checked.

Amendment 2027-01-02 (combined XIRR): when more than one fund holds units, the total
XIRR values every held fund on one date, the latest on which each has a price at most
`allotment-max-days` old. It is withheld as `NO_COMMON_DATE` if that date is more than
`allotment-max-days` behind the newest price, and as `TRADE_AFTER_COMMON_DATE` if money
moved after it. Value, gain and each fund's own figures still use each fund's latest
price. This replaces "funds may have different NAV dates" for the total.

Amendment 2027-01-02 (repeated requests and change history): migration
`V3__create_keys_and_change_log.sql`.

- The two create requests take an optional `Idempotency-Key` header (a UUID). The key,
  the entry's ID and the details asked for are stored in `create_request`. The same key
  and details return the first entry; other details, or a deleted entry, get 409.
- Every write of a SIP or transaction adds to `change_log` in the same transaction:
  action, whether the application did it itself, the entry before and after, and the
  time. A trigger refuses updates and deletes of its rows. Nothing earlier is filled in.
- `GET /api/v1/portfolio/entries/{id}/changes` reads it.
