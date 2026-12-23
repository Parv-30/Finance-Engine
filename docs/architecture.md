# Architecture

This describes the code as it stands at the end of phase 0. Anything marked
"planned" is not built.

## Overview

One Spring Boot application (Java 21, Spring Boot 4.2.1, one Maven module) and one
PostgreSQL 17 database.

```mermaid
flowchart LR
  client["Local client"] -->|"HTTP on 127.0.0.1"| trace
  subgraph app["Spring Boot application"]
    trace["Trace ID filter"] --> security["Security: Basic login, CSRF"]
    security --> actuator["Actuator: health, info, metrics"]
    flyway["Flyway, once per module, at startup"]
  end
  actuator -->|"readiness check"| db[("PostgreSQL: finance_engine")]
  flyway --> db
  env[".env: DB_PASSWORD, APP_PASSWORD"] -.-> app
```

## Modules

The modules exist as packages with a description of what each will own. They contain
no classes yet.

| Module | Will own (planned) | Database schema |
|---|---|---|
| engine | Workflows, job queue, run history, outbox | `engine` |
| marketdata | Share prices, fund NAVs and holdings | `marketdata` |
| filings | Documents and extracted figures | `filings` |
| research | Scores and shortlists | `research` |
| portfolio | SIPs and holdings | `portfolio` |
| ai | Model calls, rate limit, repair proposals | `ai` |
| web | API and site, no data | none |

Each module has an `api` package, the only part other modules may use, and an
`internal` package. `web` has only `internal`.

### Allowed dependencies

`A --> B` means code in A may use B's `api` package. These are the rules the tests
enforce, not calls that exist today.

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
| `platform.trace` | Request trace IDs, and `TraceContext.runWith` to run a block under a given ID |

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
- A source scan, for SQL inside strings and migration files, that fails when a
  module names another module's schema after `from`, `join`, `into`, `references`,
  `truncate`, `update`, `table`, `index ... on` or `delete from ... using`

Deliberately wrong fixtures show that the rules and the scan do fail. The scan is a
guard against mistakes, not a security control: the database does not stop one
module from reading another's schema.

## Database

```mermaid
flowchart TB
  subgraph server["PostgreSQL 17 on localhost:5432, role finance"]
    subgraph main["finance_engine (application)"]
      m["engine, marketdata, filings, research, portfolio, ai"]
    end
    subgraph test["finance_engine_test (tests only)"]
      t["the same six schemas, rebuilt each test run"]
    end
  end
```

At startup, Flyway runs once for each schema, with scripts from
`db/migration/<module>/` and a separate `flyway_schema_history` table. There are no
scripts yet, so the result is six schemas holding only their history tables.
Data access will use Spring `JdbcClient`, not JPA
([ADR 0006](adr/0006-jdbc-and-flyway-per-module.md)).

### Test database protection

```mermaid
flowchart TD
  start["Application started from the test classpath"] --> force["Set the datasource URL and user to the test database"]
  force --> check{"current_database() is finance_engine_test?"}
  check -->|No| fail["Fail before changing anything"]
  check -->|Yes| lock["Once per test JVM: take an advisory lock, drop the six schemas"]
  lock --> migrate["Flyway migrates"]
  migrate --> truncate["Before each @DatabaseTest method: check again, truncate module tables"]
```

- The initializer is registered in `src/test/resources/META-INF/spring.factories`,
  so tests do not have to ask for it
- It also refuses `spring.flyway.url`
- Test code outside the `support` package may not open its own database connections
  or replace the application initializers; an ArchUnit rule checks this
- The protection is in test code. The `finance` role has access to both databases
- A process started by a test can set `finance.test.reset-schemas=false` to keep the
  data; nothing does this yet

## HTTP interface

There are no application endpoints yet, only the Actuator ones. The server binds to
`127.0.0.1` and has no TLS.

| Path | Login | Returns |
|---|---|---|
| `GET /actuator/health` | No | Status and the group names `liveness` and `readiness` |
| `GET /actuator/health/liveness` | No | Status |
| `GET /actuator/health/readiness` | No | Status; includes the database check |
| `GET /actuator/info` | Yes | Application information; none is configured yet |
| `GET /actuator/metrics` | Yes | Metric names; `/actuator/metrics/{name}` for one |

Conventions that apply to every request:

- **Login:** HTTP Basic, user `owner`, password from `APP_PASSWORD`, stored in memory
  as a BCrypt hash. No server session and no logout. A read request without a valid
  login gets 401, except on the health paths
- **CSRF:** a state-changing request needs the token from the `XSRF-TOKEN` cookie
  sent back in the `X-XSRF-TOKEN` header, otherwise it gets 403
- **Trace ID:** every response has `X-Trace-Id`, 32 hexadecimal characters. A value
  sent by the caller is ignored

## Logging and shutdown

- Each request is logged with its method, path and status, never the query string or
  body
- Log lines written while handling a request carry the trace ID
- Logs are plain text by default. Boot's JSON format can be selected with
  `logging.structured.format.console=ecs`
- Shutdown is graceful, with a limit of 30 seconds

## Planned: engine and events

Phase 0 contains no engine code: no interfaces, tables, scheduler or workers. The
intended workflow definitions, run and step states, tables, idempotency rules and
events are outlined in
[RFC 0001](rfcs/0001-skeleton-and-engine-contracts.md) for phase 1 and later. In
that outline, modules register workflow steps as beans with `engine.api` and the
engine calls them through its own interface
([ADR 0005](adr/0005-modules-register-with-engine.md)).
