# API reference, version 1

Base address: `http://127.0.0.1:8090` (change the port with `SERVER_PORT`). The
server listens on `127.0.0.1` only and has no TLS.

## Conventions

- **Login:** HTTP Basic, user `owner`, password from `APP_PASSWORD`. No server
  session. Every `/api` request without a valid login gets 401 (a change without a
  CSRF token is refused with 403).
- **CSRF:** a `POST`, `PUT` or `DELETE` must send back the value of the `XSRF-TOKEN`
  cookie in the `X-XSRF-TOKEN` header. A `GET` with the login sets the cookie.
  Without the token the answer is 403.
- **Trace ID:** every response has `X-Trace-Id`, 32 hexadecimal characters. A value
  sent by the caller is ignored.
- **Times** are ISO-8601 instants in UTC; **dates** are `yyyy-MM-dd`.
- **Decimals** in portfolio bodies and NAV points are JSON strings.
- **Errors** from these endpoints are `application/problem+json`. An unexpected
  error is a 500 with no exception message. Refusals by the login and CSRF checks
  happen earlier and do not have this format.
- **Paths** are written to the log (without the query string), so they hold no fund
  code and no amount: only workflow names, consumer names and IDs.

| Method and path | Purpose |
|---|---|
| `GET /api/v1/workflows` | Registered workflows |
| `POST /api/v1/workflows/{name}/runs` | Start a run |
| `GET /api/v1/runs` | List runs |
| `GET /api/v1/runs/{runId}` | One run with steps and attempts |
| `POST /api/v1/runs/{runId}/retry` | Retry a failed run |
| `GET /api/v1/events/dead` | Event deliveries that gave up |
| `POST /api/v1/events/dead/{eventId}/{consumer}/retry` | Deliver one again |
| `GET /api/v1/marketdata/schemes` | Search funds |
| `GET /api/v1/marketdata/navs` | NAV history of a fund |
| `GET /api/v1/marketdata/navs/summary` | What NAV data is stored |
| `GET /api/v1/marketdata/navs/held` | Rows held for review |
| `POST /api/v1/marketdata/navs/held/{id}/accept` | Store a held price |
| `POST /api/v1/marketdata/navs/held/{id}/reject` | Reject a held row |
| `GET /api/v1/marketdata/nav-jobs` | Reload and backfill jobs |
| `POST /api/v1/marketdata/nav-jobs` | Start a job |
| `POST /api/v1/marketdata/nav-jobs/{id}/cancel` | Cancel a job |
| `GET`, `POST /api/v1/portfolio/sips` | List and add SIPs |
| `PUT /api/v1/portfolio/sips/{id}` | Change a SIP |
| `GET`, `POST /api/v1/portfolio/transactions` | List and add transactions |
| `PUT`, `DELETE /api/v1/portfolio/transactions/{id}` | Change or delete one |
| `POST /api/v1/portfolio/transactions/confirm` | Confirm several SIP payments |
| `GET /api/v1/portfolio/entries/{id}/changes` | Change history of a SIP or transaction |
| `GET /api/v1/portfolio/summary` | Figures per fund and in total |
| `GET /api/v1/portfolio/history` | Invested and value by date |
| `GET`, `POST /api/v1/companies` | List and add companies |
| `PUT /api/v1/companies/{id}` | Replace a company's details |
| `POST /api/v1/prices/import` | Import share price files |
| `GET /api/v1/prices/held` | Price lines held for review |
| `POST /api/v1/prices/held/{id}/accept`, `.../reject` | Decide a held line |
| `GET /api/v1/companies/{id}/prices` | A company's share prices |
| `GET`, `POST /api/v1/companies/{id}/actions` | List and record corporate actions |
| `POST /api/v1/actions/{id}/cancel` | Cancel a corporate action |
| `GET`, `PUT /api/v1/companies/{id}/site` | A company's document site |
| `POST /api/v1/companies/{id}/site/collect` | Collect documents from it |
| `GET /api/v1/companies/{id}/documents` | A company's documents |
| `PUT /api/v1/documents/{id}` | Change a document's details |
| `GET /api/v1/documents/{id}/content` | Download a stored document |
| `POST /api/v1/filings/inbox-scan` | Store the files in the inbox |
| `POST /api/v1/filings/sheets-import` | Import typed figure sheets |
| `POST /api/v1/documents/{id}/read-xbrl` | Read statements from an XBRL file |
| `GET /api/v1/companies/{id}/statements` | A company's stored statements |
| `GET /api/v1/statements/held` | Statements held for review |
| `POST /api/v1/statements/{id}/accept`, `.../reject` | Decide a held statement |
| `POST /api/v1/documents/{id}/reads` | Read a statement from a stored PDF |
| `GET /api/v1/filings/reads`, `.../reads/{id}` | PDF reads and their lines |
| `GET /api/v1/filings/reads/{id}/sheet` | A reading as a sheet |
| `GET /api/v1/documents/{id}/pages/{n}/image` | Picture of a PDF page |
| `GET /api/v1/filings/accuracy` | PDF reader against XBRL |
| `GET /api/v1/companies/{id}/score` | Score of a company |
| `GET`, `POST /api/v1/research/rule-sets` | List and save screening rules |
| `POST /api/v1/research/screen` | Screen companies |
| `GET`, `POST /api/v1/research/shortlists` | List and save shortlists |
| `GET /api/v1/research/shortlists/{id}` | One saved shortlist |
| `GET /api/v1/research/fund-rankings` | Fund rankings |
| `GET /api/v1/analysis/state` | Whether the model can be asked |
| `GET /api/v1/documents/{id}/notes/preview` | What risk notes would send |
| `POST /api/v1/documents/{id}/notes` | Ask for risk notes |
| `GET /api/v1/companies/{id}/notes` | A company's risk notes |
| `GET /api/v1/companies/{id}/explanation/preview` | What an explanation would send |
| `GET`, `POST /api/v1/companies/{id}/explanation` | Read or ask for an explanation |
| `GET /api/v1/repairs` | Repairs, newest first |
| `POST /api/v1/repairs/{id}/approve`, `.../reject` | Decide a proposed repair |
| `POST /api/v1/ask` | Ask a question of the stored data |
| `GET /api/v1/alerts` | What needs attention |
| `GET`, `DELETE /api/v1/interests` | What was learned; erase it |
| `POST /api/v1/interests/hint/match` | Find topics in typed text |
| `PUT /api/v1/interests/hint` | Set the hint |
| `POST /api/v1/interests/activity` | Record an open, save or dismissal |
| `GET /api/v1/suggestions` | Companies or funds that match |
| `GET`, `PUT /api/v1/companies/{id}/topics` | A company's topics |
| `POST /api/v1/interests/graph/rebuild` | Rewrite the graph |

The website's files are served at `/` by the same application and also need the
login. Responses carry `Content-Security-Policy: default-src 'self'`.

## Engine

### `GET /api/v1/workflows`

Each workflow name once, with its latest version. There are eight:
`marketdata.nav-collection`, `marketdata.nav-backfill`, `marketdata.nav-reload`,
`filings.collect-site`, `filings.read-pdf`, `filings.risk-notes`, `research.explain`
and `engine.repair`. The `filings` and `research` ones need input, so start them with
their own requests, not by name: [site collection](#sites), [PDF reads](#pdf-reads),
[risk notes](#risk-notes) and [explanations](#explanations). `engine.repair` is started
by the engine when a step dies; do not start it by hand.

```json
[{"name": "marketdata.nav-collection", "version": 1,
  "dailyZone": "Asia/Kolkata", "lastScheduledDate": "2026-12-23"}]
```

`dailyZone` is null for a workflow without a daily run, or when the daily run is
switched off. `lastScheduledDate` is null until a scheduled run exists.

### `POST /api/v1/workflows/{name}/runs`

The body is optional. It may hold only `runKey`: 1 to 64 letters, digits or
hyphens, as a JSON string.

```json
{"runKey": "month-end"}
```

Answer: 202 with `{"runId": "..."}`. The stored key is `manual:<runKey>`, with a
random one when none is given. Repeating a key returns the same run, whatever state
it is in, and starts nothing new. A manual run does not count as the day's
scheduled run.

Backfill and reload are started with [NAV jobs](#nav-jobs), not here: starting them
by name creates no job.

| Status | When |
|---|---|
| 400 | Unreadable body, another field, or an invalid `runKey` |
| 404 | No workflow has this name |

### `GET /api/v1/runs`

Newest first.

| Parameter | Meaning |
|---|---|
| `workflow` | Workflow name; optional |
| `status` | `RUNNING`, `SUCCEEDED` or `FAILED`; optional |
| `limit` | 1 to 200, default 50 |

```json
[{"id": "0b8f3f0e-6f55-4a53-9d1b-2f6f3c1a7e10",
  "workflowName": "marketdata.nav-collection", "workflowVersion": 1,
  "runKey": "daily:2026-12-23", "status": "SUCCEEDED",
  "traceId": "4f0c...", "createdAt": "2026-12-23T04:10:00Z",
  "finishedAt": "2026-12-23T04:10:21Z"}]
```

`finishedAt` is null while the run is running. An invalid parameter gets 400.

### `GET /api/v1/runs/{runId}`

```json
{"run": { "...": "as in the list" },
 "steps": [{"name": "load-latest", "seq": 2, "status": "SUCCEEDED", "attempt": 1,
            "availableAt": "2026-12-23T04:10:05Z", "lastError": null,
            "output": "{\"inserted\":8870,\"held\":0,\"skippedZero\":0}",
            "attempts": [{"attempt": 1, "workerId": "worker-1234-1",
                          "startedAt": "2026-12-23T04:10:05Z",
                          "finishedAt": "2026-12-23T04:10:09Z",
                          "outcome": "SUCCEEDED", "error": null}]}]}
```

The figures are an example only.

- A step appears once the step before it has succeeded.
- Step `status`: `READY` (also while waiting to retry), `RUNNING`, `SUCCEEDED` or
  `DEAD`.
- Attempt `outcome`: `SUCCEEDED`, `FAILED`, `TIMED_OUT` or `LEASE_EXPIRED`; null
  while running. A deferred attempt (the source was unreachable, or a backfill is
  waiting between requests) is not listed; its reason is in `lastError`.
- `output` is a string holding the step's JSON; null until the step succeeds.

| Step | Fields in `output` |
|---|---|
| `fetch-latest` | `sha256`, `url`, `path`, `sizeBytes`, `fetchedAt` |
| `load-latest` | `inserted`, `held`, `skippedZero` |
| `fetch-history` | as `fetch-latest`, plus `coversThrough`; `{}` when history is off |
| `load-history` | `inserted`, `held`, `skippedZero` |
| `fetch-range` (backfill) | `jobId`, `sequence`, the file's fields and `from` |
| `load-range` (backfill), `reload-file` (reload) | `inserted`, `held`, `skippedZero` |

A job step whose job was cancelled returns `{}`. The counts are per load, so a row
repeated in a later file is counted again. Errors: 400 if `runId` is not a UUID, 404
if there is no such run.

### `POST /api/v1/runs/{runId}/retry`

No body. Answer: 202 with no content. The dead step becomes due again with its
attempts reset, and the run goes back to `RUNNING`. Earlier attempts are kept.

| Status | When |
|---|---|
| 400 | `runId` is not a UUID |
| 404 | No such run |
| 409 | The run is not `FAILED` |

## Dead event deliveries

### `GET /api/v1/events/dead`

Deliveries that failed 5 times (the default), latest failure first. `limit` is 1 to
200, default 50.

```json
[{"eventId": "...", "consumer": "portfolio.allot",
  "eventType": "marketdata.nav-updated", "eventVersion": 1, "attempts": 5,
  "lastError": "java.lang.IllegalStateException", "traceId": "4f0c...",
  "occurredAt": "2026-12-23T04:10:09Z", "failedAt": "2026-12-23T04:17:00Z"}]
```

`lastError` is only the exception's class name. The event's payload is not returned.

| Consumer | Event |
|---|---|
| `portfolio.allot` | `marketdata.nav-updated` |
| `portfolio.reallot` | `marketdata.nav-corrected` |
| `portfolio.allot-after-job` | `marketdata.nav-job-finished` |
| `marketdata.nav-job` | `marketdata.nav-job-advanced` |
| `engine.repair-starter` | `engine.step-dead` |
| `interests.learn` | `interests.changed` |
| `interests.shortlisted` | `research.shortlist-saved` |

### `POST /api/v1/events/dead/{eventId}/{consumer}/retry`

No body. Answer: 202. The delivery becomes due again with its attempts reset.

| Status | When |
|---|---|
| 400 | `eventId` is not a UUID, or `consumer` is not 1 to 100 letters, digits, `.`, `_` or `-` |
| 404 | No dead delivery matches |

## Market data

### `GET /api/v1/marketdata/schemes`

| Parameter | Meaning |
|---|---|
| `q` | 2 to 100 characters: part of a name, or a whole scheme code or ISIN. Required |
| `limit` | 1 to 50, default 20 |

Exact code or ISIN matches come first, then by name. Nothing in `q` is a wildcard.

```json
[{"schemeCode": 100000, "name": "Example Fund", "plan": "Direct",
  "option": "Growth", "isinGrowth": "INF000000000"}]
```

The values are made up. An invalid parameter gets 400.

### `GET /api/v1/marketdata/navs`

`scheme` (code), `from` and `to` (dates, inclusive) are all required.

```json
[{"date": "2026-12-22", "nav": "125.0000"}]
```

Oldest first. A fund with no stored price gives `[]`. 400 for a missing or
unreadable parameter, or `from` after `to`.

### `GET /api/v1/marketdata/navs/summary`

```json
{"coveredThrough": "2026-12-23", "latestNavDate": "2026-12-22",
 "schemes": 14000, "navRows": 25000, "heldRows": 0}
```

The figures are an example only. `coveredThrough` is the last date for which a
history range was loaded. It and `latestNavDate` are null while there is nothing to
report.

### `GET /api/v1/marketdata/navs/held`

`limit` is 1 to 200, default 50 (400 otherwise). Undecided rows come first, newest
first within each group.

```json
[{"id": 41, "reason": "differs from the stored NAV", "fileSha256": "...",
  "lineNumber": 812, "rawLine": "...", "heldAt": "2026-12-23T04:10:09Z",
  "resolution": null, "acceptable": true}]
```

`rawLine` is the line from the file, cut at 500 characters. The same line held for
the same reason is kept once. `resolution` is null, `ACCEPTED` or `REJECTED`.
`acceptable` says whether the row can still be accepted.

| `reason` | Meaning |
|---|---|
| `wrong field count` | The line does not have 8 fields |
| `scheme code is not an integer` | |
| `NAV is not a decimal of zero or more` | |
| `date does not parse` | |
| `date is after today` | Today in Asia/Kolkata |
| `differs from the stored NAV` | A load never overwrites a stored NAV |
| `conflicting prices for this scheme and date` | A file gave two prices and none was stored |
| `zero NAV after a real price` | The scheme had a price on an earlier date |
| `price moved too far from the earlier price` | A new price is too far from the fund's neighbouring one |

A new price is held for a jump when it differs from the last accepted price of the
fund, stored or in the same file, by more than 25 percent (50 percent when the two
are more than 7 days apart). Prices more than 30 days apart are not compared, and
neither is a move of 0.01 or less. Older history is checked backwards, from the
newer stored price. A fund's first price has nothing to be compared with. The limits
are `finance.marketdata.nav.max-jump-percent` (25, at least 1) and
`finance.marketdata.nav.jump-max-gap-days` (30). Jump rows count towards the share
of held rows that rejects a whole file.

### `POST .../navs/held/{id}/accept` and `.../reject`

No body. Answer: 204.

- **Accept** works for the reasons `differs from the stored NAV`,
  `conflicting prices for this scheme and date` and
  `price moved too far from the earlier price`, with a price above zero. It stores
  or replaces that price, records the old value, rejects other open conflict rows
  for the same fund and date, and publishes `marketdata.nav-corrected`. A later load
  of the replaced value is ignored. A rejected row may still be accepted.
- After a real change of price level, accept the held row nearest in date to the
  stored prices. The next load of the other days then compares them with it. Days
  too old for the daily download need a [reload](#nav-jobs).
- **Reject** changes no price. A value rejected as a jump is not stored or held
  again for that fund and date.

| Status | When |
|---|---|
| 400 | `id` is not a whole number |
| 404 | No such row |
| 409 | The row cannot be accepted, or is already decided (the reason is in `detail`) |

## NAV jobs

A job is a chain of short runs. Only one job can be unfinished at a time.

### `POST /api/v1/marketdata/nav-jobs`

```json
{"kind": "RELOAD"}
```

`kind` is `RELOAD` or `BACKFILL`. A backfill may also have `"scope":
"DIRECT_GROWTH"`. Answer: 202 with `{"jobId": "..."}`.

- `RELOAD` loads every stored file again, oldest first, without moving coverage.
- `BACKFILL` downloads past history back to the start date of the earliest SIP, in
  ranges of at most 31 days, at least 2 minutes apart, stores only the funds held,
  and then starts a reload. The request cannot choose the date.
- With scope `DIRECT_GROWTH` it goes back five years and 14 days instead, needs no
  SIP, and also stores every Direct Growth fund (see [Top funds](user-guide.md#top-funds)).

| Status | When |
|---|---|
| 400 | Unreadable body, no `kind`, or scope `DIRECT_GROWTH` on a reload |
| 409 | A job is unfinished; or, for a backfill, there is no SIP (held funds), backfill is switched off, or no NAV history has been collected yet |

### `GET /api/v1/marketdata/nav-jobs`

The newest 50 jobs.

```json
[{"jobId": "...", "kind": "BACKFILL", "status": "RUNNING", "sequence": 3,
  "targetFrom": "2024-01-05", "cursor": "2026-10-01",
  "createdAt": "2026-12-24T05:00:00Z"}]
```

`status` is `RUNNING`, `FINISHED` or `CANCELLED`. `sequence` is the number of the run
the job is at. `targetFrom` and `cursor` (the start of the last range loaded) may be
null. A job stays `RUNNING` when one of its runs fails: retry that run, or cancel
the job.

### `POST /api/v1/marketdata/nav-jobs/{id}/cancel`

No body. Answer: 202. 404 if there is no such job, 409 if it is not running.

## Portfolio

Request bodies are strict: an unknown field, a wrong JSON type or an unreadable
value gets 400. Amounts and units are **strings** holding a plain decimal number.
Error details never repeat the value sent.

| Value | Rule |
|---|---|
| Amount | Positive, below 1,000,000,000, at most 2 decimal places |
| Units | Positive, below 1,000,000,000, at most 4 decimal places |
| Dates | `yyyy-mm-dd`, not before 1995-01-01 (setting `earliest-date`) |
| Trade date | Not in the future |
| Fund | `schemeCode` must be a stored fund |

### `GET`, `POST /api/v1/portfolio/sips`

```json
{"schemeCode": 100000, "amount": "1000.00", "dayOfMonth": 5,
 "startDate": "2024-01-05", "endDate": null}
```

`endDate` is optional and not before `startDate`; `dayOfMonth` is 1 to 31 (a shorter
month uses its last day). `POST` answers 201 with the SIP, which also has `id`. One
purchase is created for each month that has fallen due. `GET` lists SIPs.
`POST` takes an optional [`Idempotency-Key`](#idempotency-key) header.

### `PUT /api/v1/portfolio/sips/{id}`

```json
{"amount": "1500.00", "endDate": null}
```

Both fields are required, though `endDate` may be null. The change applies from
today: purchases already due keep the old amount, and moving the end later does not
bring back the months that had ended. Answer: 200 with the SIP. There is no
`DELETE` for a SIP.

### `GET`, `POST /api/v1/portfolio/transactions`

```json
{"schemeCode": 100000, "kind": "BUY", "tradeDate": "2024-02-01",
 "amount": "5000", "units": "40.000"}
```

`kind` is `BUY` or `SELL`. `units` is optional for a buy and required for a sell;
for a sell, `amount` is the money received. `POST` answers 201 with the row:

```json
{"id": "...", "sipId": null, "dueDate": null, "schemeCode": 100000,
 "kind": "BUY", "tradeDate": "2024-02-01", "amount": "5000",
 "status": "ALLOTTED", "units": "40.000", "unitsSource": "ENTERED",
 "nav": null, "navDate": null, "payment": null}
```

`status` is `PENDING` (no certain price yet), `ALLOTTED` or `SKIPPED`.
`unitsSource` is `ENTERED`, `NAV` or null; `nav` and `navDate` are set when it is
`NAV`.

`POST` takes an optional [`Idempotency-Key`](#idempotency-key) header.

### Idempotency-Key

Both `POST` requests that create a SIP or a transaction accept a header
`Idempotency-Key` holding a UUID, so that a request sent again adds nothing.

- Without the header every request adds a new entry.
- The same key with the same details answers 201 with the entry first added, as it
  is now. `1000` and `1000.00` count as the same.
- The same key with different details gets 409.
- The same key after the transaction it added was deleted gets 409.
- A key that is not a UUID gets 400.

### `PUT /api/v1/portfolio/transactions/{id}`

Any of `tradeDate`, `amount`, `units` (strings) and `skipped` (true or false); a
field left out or null is unchanged. Answer: 200 with the row. Entered units are
never recalculated. Units worked out from a NAV are worked out again when the date
or amount changes.

`payment` (`CONFIRMED` or `FAILED`) records what became of a SIP payment. `FAILED`
makes the row `SKIPPED`, so it never counts; `CONFIRMED` counts it again. A row
without a SIP, or `payment` together with `skipped`, gets 400. `skipped` false
clears `FAILED`, and `skipped` true clears `CONFIRMED`. Until it is said, `payment`
is null and the row counts as before.

### `DELETE /api/v1/portfolio/transactions/{id}`

Answer: 204. Only rows without a SIP can be deleted; mark a SIP's row skipped.

### `POST /api/v1/portfolio/transactions/confirm`

```json
{"ids": ["0b8f3f0e-6f55-4a53-9d1b-2f6f3c1a7e10"]}
```

Marks the SIP payments `CONFIRMED`. `ids` holds 1 to 10,000 transaction IDs. Answer:
204. Rows already confirmed are left as they are. Every row is checked first, so
either all are confirmed or none: 400 for a row without a SIP, 404 for an unknown
ID, 409 if a row is `SKIPPED` (failed or skipped).

| Status (portfolio changes) | When |
|---|---|
| 400 | Invalid field or value, unknown fund, unreadable body, an ID that is not a UUID, or an `Idempotency-Key` that is not a UUID |
| 404 | No such SIP or transaction |
| 409 | A sell would exceed the units held on its date (skipping or failing a payment a sell needs says to correct the sell first); deleting a SIP's row; confirming a skipped or failed payment; or an `Idempotency-Key` used with other details, or whose transaction was deleted |

### `GET /api/v1/portfolio/entries/{id}/changes`

What was done to one SIP or transaction, oldest first. `id` is its ID.

```json
[{"at": "2026-12-24T05:00:00Z", "action": "CHANGED", "automatic": false,
  "before": {"amount": "1000.00", "endDate": null},
  "after": {"amount": "1500.00", "endDate": null}}]
```

The values are made up and the objects are cut short.

- `action` is `CREATED`, `CHANGED` or `DELETED`. `before` is null for `CREATED` and
  `after` is null for `DELETED`.
- `before` and `after` hold the whole entry. Their values are strings or null. A SIP
  has `schemeCode`, `amount`, `dayOfMonth`, `startDate` and `endDate`; a transaction
  has `sipId`, `dueDate`, `schemeCode`, `kind`, `tradeDate`, `amount`, `status`,
  `units`, `unitsSource`, `nav`, `navDate` and `payment`.
- `automatic` is true for what the application did itself, such as creating a SIP's
  monthly purchase or working out units from a price.
- A write that changes nothing is not recorded. The database refuses to change or
  delete a history row.
- The history of a deleted transaction stays readable. An entry made before the
  history was kept gives `[]` until it is next changed.
- 400 if `id` is not a UUID, 404 if there is no such entry and no history.

### `GET /api/v1/portfolio/summary`

```json
{"funds": [{"schemeCode": 100000, "units": "180.000", "navDate": "2023-01-01",
            "figures": {"invested": "20000.00", "withdrawn": "0.00",
                        "value": "22464.00", "gain": "2464.00",
                        "xirrPercent": "8.00", "shortPeriod": false,
                        "pending": "0", "xirrReason": null},
            "shortSells": []}],
 "total": {"invested": "20000.00", "withdrawn": "0.00", "value": "22464.00",
           "gain": "2464.00", "xirrPercent": "8.00", "shortPeriod": false,
           "pending": "0", "xirrReason": null},
 "unconfirmed": {"count": 0, "amount": "0.00", "ids": []}}
```

The figures are the made-up hand-worked example; the number of decimals shown may
differ.

- `invested` and `withdrawn` count allotted rows; `pending` is the amount of rows
  still without a price
- `gain` is value plus withdrawn minus invested
- `value`, `gain` and `xirrPercent` are null when units are held in a fund with no
  stored price
- `xirrPercent` is also null when there is no single rate to give. `xirrReason`
  says why, and is null otherwise: `NO_PRICE`, `NOTHING_COUNTED`, `ONE_WAY` (money
  only paid in or only received), `SAME_DAY`, `TOO_HIGH` or `TOO_LOW` (above or below
  the searched range), `NO_ANSWER` (no rate fits) or `SEVERAL_ANSWERS` (more than one rate fits; none is picked).
  The total can also say `NO_COMMON_DATE` or `TRADE_AFTER_COMMON_DATE` (below)
- When more than one fund holds units, the total `xirrPercent` values all of them on
  one shared date: the latest date, not after any fund's latest price, on which each
  has a price at most `allotment-max-days` (10) old. `NO_COMMON_DATE`: there is no
  such date within 10 days of the newest price. `TRADE_AFTER_COMMON_DATE`: money
  went in or out after it. The total `value` and `gain`, and each fund's own figures,
  still use each fund's latest price
- `unconfirmed` is the SIP purchases that are counted (`ALLOTTED`) with no `payment`
  said: their number, their amount and their IDs, which
  [confirm](#post-apiv1portfoliotransactionsconfirm) takes. The amount is part of
  `invested`
- `shortSells` holds the IDs of sells of more units than the fund held on their
  date, as a corrected price can leave them. It is worked out at each request. The
  figures still count those rows, so they need checking against the statement
- `shortPeriod` is true when the flows span less than 365 days

### `GET /api/v1/portfolio/history`

```json
[{"date": "2023-01-01", "invested": "20000.00", "value": "22464.00"}]
```

One point per date on which a held fund has a NAV, each fund valued at its latest
NAV not after that date. A date is left out when a held fund has no NAV within
`allotment-max-days` (10) before it, so missing history gives a shorter graph.

## Companies

The companies chosen for study. There is no `DELETE`: change the status instead.

```json
{"name": "Example Limited", "industry": "GENERAL", "status": "LISTED",
 "symbol": "EXAMPLE", "note": null,
 "isins": [{"isin": "INE000000000", "fromDate": null}]}
```

The values are made up. A response has the same fields and `id`.

| Field | Rule |
|---|---|
| `name` | Required, at most 200 characters |
| `industry` | Required: `GENERAL`, `BANK`, `NBFC` or `INSURER` |
| `status` | Required: `LISTED`, `SUSPENDED`, `DELISTED` or `MERGED` |
| `symbol` | Optional, at most 30 characters |
| `note` | Optional, at most 2000 characters |
| `isins` | Required, 1 to 20. Each has `isin` (two capital letters, nine capital letters or digits, then a digit) and an optional `fromDate` |

Leading and trailing spaces are removed from `name`, `symbol` and `note`; a blank one
counts as not given. An unknown field or a wrong JSON type gets 400.

### `GET /api/v1/companies`

By name. `limit` is 1 to 500, default 50. A company's ISINs are ordered by
`fromDate`, those without one first.

### `POST /api/v1/companies`

Answer: 201 with the company.

### `PUT /api/v1/companies/{id}`

Replaces every detail, including the list of ISINs. `symbol`, `note` and each
`fromDate` must be present, though they may be null. Answer: 200 with the company.

| Status (company requests) | When |
|---|---|
| 400 | Invalid field or value, unreadable body, invalid `limit`, or an ID that is not a UUID |
| 404 | No such company (`PUT`) |
| 409 | Another company has one of the ISINs |

## Share prices

Dates are `yyyy-MM-dd`; prices, ratios and factors are strings.

### `POST /api/v1/prices/import`

No body. Reads every `.csv` file in `data/prices/inbox/`, with the header
`isin,trade_date,close,source`. The answer lists each file:

```json
{"files": [{"fileName": "example.csv", "stored": 10, "unchanged": 0, "held": 1,
            "rejected": null}]}
```

`rejected` says why a whole file was not taken.

### `GET /api/v1/prices/held` and `POST .../held/{id}/accept`, `.../reject`

`limit` is 1 to 200, default 50. Each row has `id`, `reason`, `fileSha256`,
`fileName`, `lineNumber`, `rawLine`, `heldAt`, `resolution` and `acceptable`.
Accept and reject answer 204; 404 if there is no such row, 409 if the decision is not
allowed.

### `GET /api/v1/companies/{id}/prices`

`from` and `to` are required.

```json
{"points": [{"date": "2026-12-22", "close": "100.00", "adjustedClose": "50.00"}],
 "breakDates": [], "suspectDates": []}
```

The values are made up. `adjustedClose` is null where it cannot be worked out. 404 if
there is no such company.

### Corporate actions

`GET /api/v1/companies/{id}/actions` lists them oldest first; `limit` is 1 to 500,
default 50, keeping the newest. `POST` to the same path records one and answers 201:

```json
{"isin": "INE000000000", "exDate": "2026-10-01", "kind": "SPLIT",
 "ratioFrom": "1", "ratioTo": "2", "sourceUrl": "https://example.com/notice"}
```

`isin`, `exDate`, `kind` and `sourceUrl` are required; `isin` must be one of the
company's. `kind` is `SPLIT`, `BONUS`, `RIGHTS`, `MERGER`, `DEMERGER` or `DIVIDEND`.
Other fields are `ratioFrom`, `ratioTo`, `newIsin` and `factor`; which ones are
accepted depends on the kind (400 with the reason). A different action of the same
kind on the same date gets 409. `POST /api/v1/actions/{id}/cancel` cancels one.

## Filing requests

Bodies are strict: an unknown field or a wrong JSON type gets 400. `limit` is 1 to
500, default 50. Errors are 400 for an invalid value, 404 for an unknown company,
document, statement, read or page, and 409 where the current state does not allow the
request.

### Sites

`PUT /api/v1/companies/{id}/site` replaces the entry. `GET` returns it, or 404 if
there is none.

```json
{"listingUrl": "https://example.com/investors", "documentHosts": ["example.com"],
 "termsUrl": "https://example.com/terms", "termsReadOn": "2026-12-01",
 "termsNote": null, "verdict": "ALLOWED", "riskAcceptedOn": null}
```

All seven fields must be present; the four from `termsUrl` to `verdict` and
`riskAcceptedOn` may be null. Addresses are HTTPS, and there are at most 10 hosts.
`verdict` is `ALLOWED` (needs the terms address and date read), `UNCLEAR` or
`FORBIDDEN`; a risk can be accepted only for `UNCLEAR`. Changing the listing address
or hosts of a stored entry clears its verdict and accepted risk. The answer adds
`companyId`, `state` (`ACTIVE` or `BLOCKED`) and `blockedReason`. A site that refuses
a request is blocked until a `PUT` with `"reactivate": true`.

`POST .../site/collect` answers 202 with `{"runId": "..."}`. It gets 409 if there is
no entry, scraping is off (`finance.filings.scrape-enabled`), or the entry is not
active with terms `ALLOWED`, or `UNCLEAR` with the risk accepted, or the fetcher
otherwise refuses it.

### Documents

`GET /api/v1/companies/{id}/documents` returns `id`, `companyId`, `sha256`, `source`
(`SITE` or `INBOX`), `url`, `originalName`, `kind`, `status` (`LISTED` or `STORED`),
`publishedOn`, `firstSeenAt`, `storedAt` and `problem`.

`PUT /api/v1/documents/{id}` takes `kind` (`UNKNOWN`, `ANNUAL_REPORT`,
`FINANCIAL_RESULTS` or `OTHER`), `publishedOn` (required, may be null) and optionally
`url`, which can change only on a `LISTED` document and must be on a host of the
company's site entry.

`GET .../content` downloads a stored file as an attachment; 409 if not stored.

`POST /api/v1/filings/inbox-scan` stores the `.pdf`, `.xml`, `.xbrl` and `.zip` files
of `data/filings/inbox/` whose names start with a company's ISIN and a space, `_`, `.`
or `-`. It answers `added`, `alreadyStored` and `refused` (`file`, `reason`).

### Statements

`POST /api/v1/filings/sheets-import` reads every `.csv` in `data/filings/inbox/`. The
first line is:

```
isin,period_end,basis,audited,unit_scale,item,value,page,document_sha256,published_on
```

`basis` is `STANDALONE` or `CONSOLIDATED`, `audited` is `true`, `false` or `unknown`,
`unit_scale` is a power of ten up to 1000000000, `item` is a lower-case item name such
as `profit_before_tax`, and only `published_on` may be empty. A file is taken whole or
not at all. The answer has `added`, `unchanged`, `held` and `rejected` (`file`,
`problems`).

`POST /api/v1/documents/{id}/read-xbrl` (no body) reads a stored XBRL file of general
companies, banks or NBFCs and returns the statements newly stored; one already stored
is left out. A file that cannot be read gets 400.

`GET /api/v1/companies/{id}/statements` and `GET /api/v1/statements/held` return
statements with `id`, `companyId`, `periodEnd`, `months`, `basis`, `revision`,
`audited`, `currency`, `unitScale`, `documentId`, `origin` (`SHEET`, `XBRL` or
`PDF`), `publishedOn`, `recordedAt`, `status` (`ACCEPTED`, `HELD` or `REJECTED`),
`holdReasons`, `decisionNote` and `figures` (`item`, `value`, `page`, `tag`,
`context`), `acceptedBy` and `evidence`. `page` comes from a sheet or a PDF reading;
`tag` and `context` come from XBRL. `acceptedBy` is `OWNER`, `CHECKS` (accepted
automatically) or null (accepted on import, or never accepted); it stays after a
later rejection. `evidence` lists what the checks accepted it on, else it is empty.

`POST /api/v1/statements/{id}/accept` needs `{"note": "..."}`; `reject` may have one.
Both answer with the statement. Only a held one can be accepted, and only a held one
or one accepted by checks rejected (409).

### PDF reads

A read is done by the application's own code, without any AI. What it makes is held
for review unless automatic acceptance is switched on
(`finance.filings.auto-accept-reader-version`, empty by default).

`POST /api/v1/documents/{id}/reads` answers 202 with `{"readId", "runId"}`:

```json
{"periodEnd": "2025-03-31", "basis": "CONSOLIDATED",
 "pages": {"balanceSheet": [41], "profitAndLoss": [42, 43]}}
```

`periodEnd` must have passed. `pages` may be left out or null to have them found by
their headings; either list may be left out, but not both, and each has at most 10
pages, numbered from 1 to 1000. It gets 409 if the document is not a stored PDF or
another read is unfinished.

`GET /api/v1/filings/reads` returns the newest first, with `id`, `documentId`,
`periodEnd`, `basis`, `pages` (null until found), `status`, `problems`,
`readerVersion`, `runId`, `createdAt` and `statementId`. `status` is `QUEUED` or
`READ` (unfinished), `HELD` (made a statement, whose own `status` says whether it was
accepted), `COMPARED` (only compared with an accepted XBRL or sheet statement),
`UNCHANGED` (its statement was stored already), `NOTHING` (no figure read) or
`FAILED`.

`GET /api/v1/filings/reads/{id}` returns `read` (as above), `lines` (printed lines a
label matched) and `unmatched` (lines with figures that none matched). Each line has
`item`, `section` (`BALANCE_SHEET` or `PROFIT_AND_LOSS`), `page`, `text`,
`currentToken`, `previousToken`, `value`, `unitScale` and `problem`; `item`, `value`,
`unitScale` and `problem` are null on an unmatched line. Decimals are strings.

`GET .../sheet` downloads the reading as a CSV attachment in the sheet format above,
with `audited` `unknown` and `published_on` empty. An item with a problem or hold
reason of its own (such as readings that differ, or a previous year column that
differs from the accepted figures) is left out, to be typed from the page. To use it,
correct it, put it in `data/filings/inbox/` and call the sheet import. It gets 409
unless the read's `status` is `HELD`; if the owner has rejected a statement of that
year and basis; if any problem or hold reason is not about
single figures (a failed second reading or sum, earnings per share far from profit, a
jump in scale, a statement page not found); or if there is no figure to give.

`GET /api/v1/documents/{id}/pages/{n}/image` returns page `n` (from 1) of a stored
PDF as `image/png`. It gets 404 for a page the file does not have and 409 if the
document is not a stored PDF or the file is refused (for example, encrypted).

### Accuracy

`GET /api/v1/filings/accuracy` compares stored readings with accepted annual XBRL
statements. It is worked out on each request and changes nothing. XBRL of the year
being judged is kept from the acceptance rule.

It returns `currentVersion`, `switchedOnVersion` (empty when automatic acceptance is
off), `filesNotRead`, `yearsHeldXbrl` and `versions`, the current one first. A version
with nothing measured is left out. Each has:

| Field | Meaning |
|---|---|
| `readerVersion` | Version of the reading rules |
| `statements`, `statementsAccepted` | Company years read; those accepted, or that would be |
| `figures`, `figuresAccepted` | Their XBRL figures; those accepted |
| `figuresJudged` | Figures that could be accepted with any of the files held, in any order |
| `uncheckedAccepted` | Figures that could be accepted and that XBRL does not give |
| `filesNotRead` | Files with XBRL for the year that this version has not read |
| `reading` | `correct`, `wrong`, `missing`, `total`, over every file with XBRL for the year; a file in `filesNotRead` counts as all missing |
| `companies`, `items` | The same counts by company and by figure |
| `wrongAccepted` | Figures that could be accepted and differ from XBRL: `companyId`, `company`, `periodEnd`, `basis`, `item`, `read`, `readUnitScale`, `xbrl`, `xbrlUnitScale`, `documentId`, `page`, `byChecks` |

## Scores and shortlists

Scores use accepted statements and stored prices. For a past `asOf`, statements are
those known on that date; prices and corporate actions are as recorded now.

`GET /api/v1/companies/{id}/score?asOf=2026-12-24` (`asOf` is required) returns
`industry`, `basis`, `periodEnd`, `statementIds`, `price` (`date`, `close`),
`metrics` (`metric`, `value`, `score`), `components`, `overall` (null unless all
four components are known), `knownMetrics`, `totalMetrics`, `warnings`,
`staleFigures`, `stalePrice`, `capitalNotIncluded` (a lender's risk score was worked
out without capital adequacy), `badLoansCompanyAlone` (a bank's net bad-loan ratio
came from its standalone statement) and `badLoansStatementId`. Decimals are strings
and null means unknown. 404 if there is no such company.

`components` are `QUALITY`, `GROWTH`, `RISK` and `VALUATION`. `warnings` are `LOSS`,
`EQUITY_NOT_POSITIVE`, `REVENUE_DOWN`, `HIGH_NPA`, `STATEMENT_HELD`,
`POSSIBLE_MISSING_ACTION`, `STALE`, `HIGH_DEBT`, `LOW_INTEREST_COVER` and
`PROFIT_WITHOUT_CASH`.

`POST /api/v1/research/screen` stores nothing. It returns `asOf`,
`scorecardVersion`, `rules`, and the listed companies as `passed`, `failed` and
`notJudged`, each with `companyId`, `companyName`, `reasons` and `score`. A reason
has a `kind` (`INDUSTRY`, `MINIMUM_SCORE`, `EXCLUDED_WARNING`, `STALE_DATA`,
`INSURER`, `SCORE_UNKNOWN` or `WARNING_UNKNOWN`) and, where it applies, a
`component` or `warning`. `POST /api/v1/research/shortlists` screens again and saves
the result (201).

The body of a new rule set (`POST /api/v1/research/rule-sets`):

```json
{"name": "Example",
 "rules": {"industries": ["GENERAL"], "minimumScores": {"QUALITY": "60"},
           "excludedWarnings": ["LOSS"], "excludeStale": true}}
```

All four fields of `rules` are required; an empty `industries` list means all.
`screen` takes `asOf` and `rules`; saving a shortlist takes `name`, `asOf` and
`rules`. A name has 1 to 200 characters. `GET /api/v1/research/shortlists` lists
saved ones and `.../shortlists/{id}` returns one. `limit` is 1 to 100, default 20.

## Fund rankings

`GET /api/v1/research/fund-rankings?group=EQUITY&category=&limit=20`. See
[Top funds](user-guide.md#top-funds) for the parameters and the method. `asOf` is the date
of the newest price used; while the history is not loaded it is the date collected up
to, or null.

Each ranked fund also has these four fields, which are not part of the score. The
first three are percent as strings, and `recoveryDays` is a number.

| Field | Meaning |
|---|---|
| `volatility` | How much the monthly returns varied, as a yearly figure; null if too few prices |
| `lowestYearReturn` | The worst of the one-year returns ending in each month; null if too few prices |
| `middleYearReturn` | The middle one of them; null with the lowest |
| `recoveryDays` | Days from the low of the worst fall back to the earlier high; zero if there was no fall, null if not yet back |

## Explanations

A language model can put a company's figures and scores into plain words. It is off
unless `finance.ai.enabled` is true. The text is written by AI: show it as plain text,
labelled as such. Nothing else reads it.

`GET /api/v1/analysis/state` returns `configured`, `model`, `callsToday` (since
midnight UTC), `dailyLimit` and `pausedUntil` (null when not paused).

`GET /api/v1/companies/{id}/explanation/preview` returns `instructions`, `text` (the
data about the company) and `contentHash`, which covers both. Nothing is sent. To them the client adds a
line telling the model to treat the data as data, and marks where the data starts and
ends.

`POST /api/v1/companies/{id}/explanation` with `{"contentHash": "..."}` from the
preview answers 202 with `{"runId"}`; follow it with `GET /api/v1/runs/{runId}`. The
same text gives the same run, and a failed one is tried again. It gets 409 if the
figures changed since the preview or the model is off or not set up. The preview and
this request get 409 if there are no figures to explain.

`GET /api/v1/companies/{id}/explanation` returns the newest: `asOf`, `text`
(paragraphs separated by a blank line), `model`, `createdAt` and `outOfDate` (the
figures are no longer the ones it was written from). It gets 404 while there is none.
All three get 404 if there is no such company.

## Risk notes

A language model picks risks, auditor's remarks and contingent liabilities out of the
pages the owner chooses, from one stored PDF marked `ANNUAL_REPORT` or
`FINANCIAL_RESULTS`. The engine keeps a note only if its quote is on the page. `topic`
and `summary` are written by AI: show them as plain text, labelled as such.
`GET /api/v1/analysis/state` says whether the model can be asked.

`GET /api/v1/documents/{id}/notes/preview?pages=3,4` returns `documentId`, `pages`,
`instructions` (the fixed ones sent with the text), `text` (the report text that would
be sent), `contentHash` (covers both), `siteVerdict` and `termsNote` (both may be null;
neither blocks). Nothing is sent. At most 20 pages.

`POST /api/v1/documents/{id}/notes` with `{"pages": [3, 4], "contentHash": "..."}` from
the preview, and no other field, answers 202 with `{"runId"}`; follow it with
`GET /api/v1/runs/{runId}`. The same text gives the same run, and a failed one is tried
again.

Both get 400 for unacceptable pages (none, more than 20, below 1 or past the end of the
file), 404 for an unknown document, and 409 if the document may not be sent (not stored,
another kind, refused PDF, a page without text, too long, or it does not name the
company). The `POST` also gets 409 if the text changed since the preview or the model is
off or not set up.

`GET /api/v1/companies/{id}/notes` returns the newest first: `id`, `documentId`,
`topic`, `quote`, `page` (of the file, for
`GET /api/v1/documents/{id}/pages/{n}/image`), `summary`, `model`, `promptVersion` and
`createdAt`, and `dropped`: how many notes of the same reply failed their checks and were
not kept. It gets 404 if there is no such company.

## Repairs

Repairs of dead steps. Only the daily NAV collection is repaired.

### `GET /api/v1/repairs`

Newest first. `limit` is 1 to 200, default 50 (400 otherwise). Each entry has `id`,
`runId`, `workflowName`, `stepName`, `status`, `proposedBy` (`RULES`, `MODEL` or
null), `reason` (why it could not be repaired, else null), `evidence` (a JSON object,
or null), `createdAt` and `decidedAt`.

| `status` | Meaning |
|---|---|
| `PROPOSED` | A reading profile waits for the owner |
| `APPLIED` | The owner approved it |
| `REJECTED` | The owner rejected it |
| `RETRIED` | A failed download was tried again by itself |
| `NOT_REPAIRABLE` | Nothing was proposed; see `reason` |

`evidence` of a proposal has `layout` (`LATEST` or `HISTORY`), `oldHeader`,
`newHeader`, `separator`, `dateFormat`, `columns` (`field`, `column`, `heading`),
`checks` (`name`, `passed`, `of`, `ok`) and `samples` (up to five funds: `schemeCode`,
`name`, `storedDate`, `storedNav`, `newDate`, `newNav`). The header lines and names come
from the downloaded file: show them as plain text.

The checks are `size`, `held rows`, `identity`, `names`, `prices`, `recent prices`,
`dates`, `new dates` and `price column`. A proposal is made only if all pass.

### `POST /api/v1/repairs/{id}/approve` and `.../reject`

No body; login and CSRF token needed. Approve answers 202: it stores the reading
profile and, if the run is still failed, retries it from the dead step, in one
transaction. Reject answers 204 and changes nothing else.

| Status | When |
|---|---|
| 400 | `id` is not a UUID |
| 404 | No repair has this ID |
| 409 | The repair is not `PROPOSED` |

## Ask

### `POST /api/v1/ask`

Login and CSRF token needed. No model is called, and the question is not stored or
logged.

```json
{"question": "What is NAV?"}
```

`question` is text of 1 to 300 characters, not blank (400 otherwise). The answer:

```json
{"topic": "GLOSSARY",
 "lines": [{"text": "NAV (net asset value) is the price of one unit of a mutual fund on a given day.",
            "writtenBy": "CODE", "sources": [1]}],
 "sources": [{"n": 1, "kind": "GLOSSARY", "label": "Our glossary: NAV", "href": null,
              "asOf": null}],
 "choices": [], "missing": []}
```

- `topic`: `COMPANY_OVERVIEW`, `COMPANY_FIGURE`, `SHARE_PRICE`, `COMPANY_RISKS`,
  `FUND`, `TOP_FUNDS`, `MY_INVESTMENTS`, `GLOSSARY`, `DATA_STATUS` or `UNKNOWN`
- A line has `text`, `writtenBy` (`CODE` or `AI`) and `sources`, and may have `value`
  (a string) and `unit`: `INR` (whole rupees, not crores), `PERCENT`, `DATE`, `SCORE`,
  `RANK` or `COUNT`
- A source `kind` is `STATEMENT_PAGE`, `STATEMENT_TAG`, `REPORT_QUOTE`, `PRICE`, `NAV`,
  `SCORECARD`, `RANKING`, `OWN_ENTRIES` or `GLOSSARY`. `href` is a page of the site
  (`#/...`) or a file of the API, and null only for the glossary. Stored AI explanations
  are cited with the kind `SCORECARD`
- `choices` (`label`, `question`) are asked again as they are
- `missing` (`text`, `href`) says what is not stored or cannot be shown

## Alerts

### `GET /api/v1/alerts`

Worked out at each request and stored nowhere.

```json
[{"kind": "ROWS_HELD", "severity": "ACT",
  "title": "2 fund price rows are waiting for your review",
  "whatToDo": "These failed a check and are not used until you accept or reject them.",
  "href": "#/review", "asOf": null}]
```

`severity` is `ACT` or `KNOW`; `asOf` may be null.

| `kind` | When |
|---|---|
| `REPAIR_WAITING` | A repair is `PROPOSED` |
| `RUN_FAILED` | A workflow's newest failed run is newer than its newest successful one |
| `DELIVERY_FAILED` | There are dead event deliveries |
| `NAVS_OLD` | The newest NAV date is more than `nav-stale-days` old |
| `ROWS_HELD` | Fund prices, company results or share prices wait for review (one alert each) |
| `PURCHASE_STUCK` | A SIP purchase is `PENDING` more than `stuck-days` after its date. `whatToDo` suggests checking with the bank only if the fund's history is loaded and its price is certain |
| `FUND_FELL` (`KNOW`) | A held fund is at least `fund-fall-percent` below its highest price of `fall-days` days |
| `SHARE_FELL` (`KNOW`) | A company that passed the newest saved shortlist is at least `share-fall-percent` below its highest adjusted close of those days |
| `NOT_CHECKED` | Something could not be checked: a part failed, no NAV is stored, or prices are missing or cannot be compared for a fall |

A fall is not reported for a share whose prices are flagged as doubtful, or that
dropped more than 12 percent in one day after its high (it may be an unrecorded split
or bonus); a `NOT_CHECKED` alert says so instead. Settings are listed in
[architecture](architecture.md#settings).

## Interests and suggestions

All need the login; `POST`, `PUT` and `DELETE` need the CSRF token. Bodies are strict: an
unknown field, a missing one or a wrong JSON type gets 400, and no refusal repeats what was
sent. Decimals are strings. Topics are named by slug (`clean-energy`). An item is
`type` (`COMPANY` or `FUND`) with `id` (a company's UUID, or a Direct Growth fund's scheme
code as a string). Suggestions match your interests and are not advice.

### `GET /api/v1/interests`

```json
{"topics": [{"slug": "clean-energy", "name": "Clean energy"}],
 "learned": [{"topic": "clean-energy", "strength": "6.000000000000",
              "share": "1.000000000000", "counts": {"HINT": 1}}],
 "saved": [{"type": "COMPANY", "id": "...", "name": "Example Limited"}],
 "dismissed": [],
 "graph": {"state": "OFF", "lastSynced": null}}
```

Values are made up and `topics`, which lists all of them, is cut short. `counts` may hold
`HINT`, `SAVE`, `SHORTLIST`, `DISMISS` and `OPEN`. `state` is `OFF`, `UNAVAILABLE`,
`BEHIND` or `IN_SYNC`.

`DELETE /api/v1/interests` answers 204 and erases activity and strengths. Company topics
stay.

### `POST /api/v1/interests/hint/match`

```json
{"text": "I like clean energy", "useModel": false}
```

Both fields are required; `text` has 1 to 200 characters. Answer: 200
`{"topics": ["clean-energy"], "matchedBy": "WORDS"}`, at most 5 topics, possibly none.
Nothing is stored. With `useModel` true, and `finance.ai.enabled` and
`finance.interests.model-hint-enabled` on, the text and the topic names are sent to the
model and `matchedBy` is `MODEL`; if that gives nothing, words are used.

### `PUT /api/v1/interests/hint`

`{"topics": ["clean-energy"]}`, 1 to 5 known topics, replacing the earlier hint. 204; 400.

### `POST /api/v1/interests/activity`

```json
{"kind": "SAVED", "type": "COMPANY", "id": "..."}
```

`kind` is `OPENED`, `SAVED`, `UNSAVED`, `DISMISSED` or `UNDISMISSED`. 202, also when
nothing changes (saving twice, or a second open on the same day); 400; 404 if there is no
such company or fund.

### `GET /api/v1/suggestions?type=&limit=`

`type` is required; `limit` is 1 to 20, default 20 (400 otherwise).

```json
{"method": "SIMPLE", "untaggedCompanies": 3, "fundsLoaded": true,
 "items": [{"type": "COMPANY", "id": "...", "name": "Example Limited", "match": "0.375",
            "reason": "Matches your interest in Clean energy (from your hint). Power and energy is related to it. This company is tagged by you.",
            "path": [{"kind": "INTEREST", "label": "Clean energy"},
                     {"kind": "RELATED", "label": "Power and energy"},
                     {"kind": "ITEM", "label": "Example Limited"}]}]}
```

The values are made up. `method` is `GRAPH` (paths from Neo4j) or `SIMPLE` (from Java).
`fundsLoaded` is false while the fund history is not loaded; the fund list is then empty.
Saved and dismissed items are not listed. A change shows a few seconds later, when the
event has been handled.

### Company topics

`GET /api/v1/companies/{id}/topics` returns
`[{"topic": "power-and-energy", "source": "OWNER", "detail": ""}]`; `source` is `OWNER` or
`SEED_FILE`, with its basis in `detail`. `PUT` with `{"topics": [...]}` replaces them all
and answers 204. 400 for an unknown topic, 404 for an unknown company.

### `POST /api/v1/interests/graph/rebuild`

No body. 202: the sync loop rewrites the graph at its next turn. 409 if the graph is off.

## Actuator

| Path | Login | Returns |
|---|---|---|
| `GET /actuator/health` | No | Status and the group names `liveness` and `readiness` |
| `GET /actuator/health/liveness` | No | Status |
| `GET /actuator/health/readiness` | No | Status; includes the database check |
| `GET /actuator/info` | Yes | Application information; none is configured |
| `GET /actuator/metrics` | Yes | Metric names; `/actuator/metrics/{name}` for one |
