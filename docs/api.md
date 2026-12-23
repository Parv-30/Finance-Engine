# API reference, version 1

Base address: `http://127.0.0.1:8090` (change the port with `SERVER_PORT`). The
server listens on `127.0.0.1` only and has no TLS.

## Conventions

- **Login:** HTTP Basic, user `owner`, password from `APP_PASSWORD`. No server
  session. Every `/api` request without a valid login gets 401 (a `POST` without a
  CSRF token is refused with 403).
- **CSRF:** a `POST` must send back the value of the `XSRF-TOKEN` cookie in the
  `X-XSRF-TOKEN` header. A `GET` with the login sets the cookie. Without the token
  the answer is 403.
- **Trace ID:** every response has `X-Trace-Id`, 32 hexadecimal characters. A value
  sent by the caller is ignored.
- **Times** are ISO-8601 instants in UTC; **dates** are `yyyy-MM-dd`.
- **Errors** from these endpoints are `application/problem+json`. An unexpected
  error is a 500 with no exception message. Refusals by the login and CSRF checks
  happen earlier and do not have this format.
- **Paths** are written to the log (without the query string), so they hold only
  workflow names and run IDs.

| Method and path | Purpose |
|---|---|
| `GET /api/v1/workflows` | Registered workflows |
| `POST /api/v1/workflows/{name}/runs` | Start a run |
| `GET /api/v1/runs` | List runs |
| `GET /api/v1/runs/{runId}` | One run with steps and attempts |
| `POST /api/v1/runs/{runId}/retry` | Retry a failed run |
| `GET /api/v1/marketdata/navs/summary` | What NAV data is stored |
| `GET /api/v1/marketdata/navs/held` | Rows held for review |

## Engine

### `GET /api/v1/workflows`

Each workflow name once, with its latest version.

```json
[{"name": "marketdata.nav-collection", "version": 1,
  "dailyZone": "Asia/Kolkata", "lastScheduledDate": "2026-12-23"}]
```

`dailyZone` is null when the daily run is switched off. `lastScheduledDate` is null
until a scheduled run exists.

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
  while running. A deferred attempt (the source was unreachable) is not listed; its
  reason is in `lastError`.
- `output` is a string holding the step's JSON; null until the step succeeds.

| Step | Fields in `output` |
|---|---|
| `fetch-latest` | `sha256`, `url`, `path`, `sizeBytes`, `fetchedAt` |
| `load-latest` | `inserted`, `held`, `skippedZero` |
| `fetch-history` | as `fetch-latest`, plus `coversThrough`; `{}` when history is off |
| `load-history` | `inserted`, `held`, `skippedZero` |

The counts are per load, so a row repeated in a later file is counted again.
Errors: 400 if `runId` is not a UUID, 404 if there is no such run.

### `POST /api/v1/runs/{runId}/retry`

No body. Answer: 202 with no content. The dead step becomes due again with its
attempts reset, and the run goes back to `RUNNING`. Earlier attempts are kept.

| Status | When |
|---|---|
| 400 | `runId` is not a UUID |
| 404 | No such run |
| 409 | The run is not `FAILED` |

## Market data

### `GET /api/v1/marketdata/navs/summary`

```json
{"coveredThrough": "2026-12-23", "latestNavDate": "2026-12-22",
 "schemes": 14000, "navRows": 25000, "heldRows": 0}
```

The figures are an example only. `coveredThrough` is the last date for which a
history range was loaded. It and `latestNavDate` are null while there is nothing to
report.

### `GET /api/v1/marketdata/navs/held`

`limit` is 1 to 200, default 50 (400 otherwise). Newest first.

```json
[{"reason": "differs from the stored NAV", "fileSha256": "...",
  "lineNumber": 812, "rawLine": "...", "heldAt": "2026-12-23T04:10:09Z"}]
```

`rawLine` is the line from the file, cut at 500 characters. The same line held for
the same reason is kept once. There is no endpoint yet to accept or remove held
rows.

| `reason` | Meaning |
|---|---|
| `wrong field count` | The line does not have 8 fields |
| `scheme code is not an integer` | |
| `NAV is not a decimal of zero or more` | |
| `date does not parse` | |
| `date is after today` | Today in Asia/Kolkata |
| `differs from the stored NAV` | A stored NAV is never overwritten |
| `conflicting prices for this scheme and date` | A file gave two prices and none was stored |
| `zero NAV after a real price` | The scheme had a price on an earlier date |

## Actuator

| Path | Login | Returns |
|---|---|---|
| `GET /actuator/health` | No | Status and the group names `liveness` and `readiness` |
| `GET /actuator/health/liveness` | No | Status |
| `GET /actuator/health/readiness` | No | Status; includes the database check |
| `GET /actuator/info` | Yes | Application information; none is configured |
| `GET /actuator/metrics` | Yes | Metric names; `/actuator/metrics/{name}` for one |
