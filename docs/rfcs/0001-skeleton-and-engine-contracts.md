# 0001: Project skeleton and engine contracts

Status: approved

## Context
No application code exists. Phase 0 builds the skeleton. Phase 1 builds a workflow
engine that collects mutual fund NAVs, so the contracts it rests on are outlined
here. See `docs/design.md`, `docs/plan.md` and ADRs 0001 to 0009.

## Goals
- `mvn verify` passes and the app starts against the locally installed PostgreSQL
- Module boundaries are checked by tests from the first commit
- `engine` has no code dependency on any other module
- Run, step, idempotency and event contracts that phase 1 can build without rework

## Non-goals
- Any engine, collector or data table (phase 1)
- React site (phase 2), NVIDIA API calls (phase 4), AI repair (phase 5)
- Compensation behaviour, circuit breakers, metrics servers, trace collectors
- Running more than one application instance in production use
- Docker, container images and Testcontainers (deferred, ADR 0009)

## Design

### Versions
To be verified during implementation against current releases before pinning.

| Item | Target |
|---|---|
| Java | 21 |
| Maven | 3.9.x, with the Maven wrapper committed |
| Spring Boot | latest stable 4.x (parent POM manages most versions) |
| PostgreSQL | 17, the server installed on the machine |
| Flyway | managed by Boot, plus `flyway-database-postgresql` |
| ArchUnit | latest 1.x, `archunit-junit5` |

Boot 4 split its auto-configuration into more starters and moved some packages
compared with 3.x. Check starter names and imports rather than copying 3.x ones.

Dependencies in phase 0: web (MVC), security, actuator, JDBC, Flyway, PostgreSQL
driver; for tests, Boot test, security test, ArchUnit. The build includes the Spring
Boot Maven plugin, so `./mvnw spring-boot:run` starts the app.

### Maven layout
One Maven project with one module (ADR 0004).

```
pom.xml
mvnw, mvnw.cmd, .mvn/
.env.example
src/main/java/com/financeengine/
src/main/resources/application.yml
src/main/resources/db/migration/<module>/
src/test/java/com/financeengine/
src/test/resources/META-INF/spring.factories
```

`*Test` classes run under Surefire (`mvn test`) and must not need a database. `*IT`
classes use `finance_engine_test` and run under Failsafe (`mvn verify`), so
PostgreSQL must be running.

### Packages

```
com.financeengine
  FinanceEngineApplication
  platform/            shared technical code: clock, security, trace, migrations
  <module>/api/        the only types other modules may use
  <module>/internal/   everything else: services, SQL, controllers, config
```

Modules: `engine`, `marketdata`, `filings`, `research`, `portfolio`, `ai`, `web`.
`platform` is not a module: it owns no data, holds no business rules and depends on
no module. `web` has only `internal` (controllers and, later, static site files).
Each package gets a `package-info.java` saying what it owns.

### Allowed dependencies

| Module | May use the `api` of |
|---|---|
| engine | nothing |
| ai | engine |
| marketdata | engine |
| filings | engine, ai |
| research | engine, marketdata, filings |
| portfolio | engine, marketdata |
| web | engine, marketdata, filings, research, portfolio |

All may use `platform`. `portfolio` and `ai` never depend on each other, and `web`
does not use `ai`, so there is no direct path for portfolio data to reach a model.
Changing this table needs an RFC.

### Boundary tests
`src/test/java/com/financeengine/architecture/`, plain `*Test` classes.

ArchUnit rules on main classes:
1. A module depends only on modules in the table above.
2. A module never touches another module's `internal`.
3. `api` packages do not depend on any `internal` package, including their own.
4. `platform` depends on no module.
5. Every class is in `platform`, a listed module's `api` or `internal`, or is the
   application class. A new top-level package fails the build.
6. `web` does not use `java.sql`, `javax.sql` or Spring JDBC.

The rules take the base package as a parameter. A second test runs them against a
small set of deliberately wrong classes under `com.archfixture` (test sources) and
asserts that they fail. Rules that match no classes yet must be allowed to pass
(`allowEmptyShould`), and the fixtures show they are not empty by mistake.

ArchUnit cannot see SQL inside strings, so a second, plain JUnit check covers
schemas: it scans each module's Java sources and migration files for
`from|join|into|update|table|references` followed by another module's schema name
and a dot, ignoring case, and fails on a match. Module schemas are never put on
the database `search_path`, so all SQL must name its schema. The scan is a guard
against mistakes, not a security control; review covers the rest.

### Database
The PostgreSQL 17 server installed on the machine, at `localhost:5432` (ADR 0009).

| Name | Use |
|---|---|
| role `finance` | login role for the app and the tests; owns both databases |
| database `finance_engine` | the app's data |
| database `finance_engine_test` | database tests only; wiped by every test run |

The owner creates them once, connected as a superuser (`psql -U postgres -h localhost`):

```sql
CREATE ROLE finance LOGIN;
\password finance
CREATE DATABASE finance_engine OWNER finance;
CREATE DATABASE finance_engine_test OWNER finance;
REVOKE CONNECT ON DATABASE finance_engine, finance_engine_test FROM PUBLIC;
```

`\password` prompts for the password, so it stays out of shell and SQL history. The
same value goes into `.env` as `DB_PASSWORD`. The app never creates roles or
databases.

Each database has the schemas `engine`, `marketdata`, `filings`, `research`,
`portfolio`, `ai`. No foreign keys, views or joins across schemas. Data access uses
Spring `JdbcClient`, not JPA (ADR 0006).

Flyway runs once per module, each with its own schema, history table and version
numbers:

- scripts in `db/migration/<module>/V<n>__<description>.sql`
- a `FlywayMigrationStrategy` bean in `platform` replaces Boot's single run and,
  for each schema, configures Flyway with `schemas`, `defaultSchema` and
  `locations` for that module, then migrates
- phase 0 has no SQL files; the run creates the six schemas and history tables.
  Implementation verifies that an empty location behaves this way
- a failed migration stops startup

### Test database

**Which database.** A test-only `ApplicationContextInitializer`, registered in
`src/test/resources/META-INF/spring.factories`, applies to every Spring application
started from the test classpath. No annotation or profile has to be remembered.

1. It sets `spring.datasource.url` to
   `jdbc:postgresql://localhost:5432/finance_engine_test` and the user to `finance`,
   above all other property sources, so neither `.env` nor an environment variable
   can redirect it.
2. It wraps the `DataSource`: before anything else uses it, it runs
   `select current_database()` and fails unless the answer is exactly
   `finance_engine_test`. This also catches a property added after step 1.

Database tests therefore start through Spring Boot and take connections only from
its `DataSource`. They do not set their own JDBC or Flyway URL and do not open
connections with `DriverManager`.

**Clean state.**
- Once per test JVM, right after the check and before Flyway: take a session
  advisory lock, held until the JVM exits (a second concurrent test run fails with a
  clear message), then `DROP SCHEMA IF EXISTS ... CASCADE` for the six schemas.
  Migrations then run from empty, so editing an unmerged migration leaves no
  checksum mismatch.
- Before each database test method: a JUnit extension truncates every table in the
  six schemas except the Flyway history tables.
- A process started by a test (the phase 1 worker kill test) sets
  `finance.test.reset-schemas=false`, so it keeps the data and takes no lock.
- Test classes do not run in parallel. Tests cannot rely on rollback alone, because
  the engine commits across several transactions.
- Background scheduling and workers are off in tests unless a test turns them on
  (applies from phase 1).

The initializer and extension are shared test support. An annotation there also
sets a test `APP_PASSWORD`, so tests do not depend on the one in `.env`.

### Configuration and secrets

| Variable | Used from | Meaning |
|---|---|---|
| `DB_PASSWORD` | phase 0 | database password |
| `APP_PASSWORD` | phase 0 | login password for the single user |
| `NVIDIA_API_KEY` | phase 4 | model API key; may stay empty |

- `.env` is ignored by Git; `.env.example` lists the names with empty values.
- The app and the tests read `.env` the same way: `application.yml` imports
  `optional:file:.env[.properties]` and sets
  `spring.datasource.password: ${DB_PASSWORD:}`. An environment variable of the
  same name takes precedence over the file.
- The path is relative to the working directory, which must be the project root.
  Maven does this; an IDE run configuration must too.
- `.env` is read as a Java properties file: no quotes, ASCII, saved without a byte
  order mark, and a backslash is an escape character.
- A blank or missing `DB_PASSWORD` or `APP_PASSWORD` stops startup with a message
  naming the variable.
- `application.yml` holds non-secret defaults:
  `jdbc:postgresql://localhost:5432/finance_engine`, user `finance`,
  `server.address=127.0.0.1`.
- Settings use `@ConfigurationProperties` with validation.
- `platform` provides the `Clock` bean (UTC). Schedules name their own zone.

### Health, logging and trace IDs
- Actuator: `/actuator/health`, with `liveness` and `readiness`; readiness includes
  the database. Without login only the status is shown. `info` and `metrics` need
  login. No other actuator endpoint is exposed.
- Graceful shutdown: `server.shutdown=graceful` with a 30 second limit.
- Logging: plain text by default; Boot's structured console logging (ECS JSON) is
  switched on with `logging.structured.format.console=ecs`. No secrets, request
  bodies or portfolio values in logs.
- Trace ID: a filter in `platform` creates a random ID per request, puts it in the
  log context as `traceId` and returns it in `X-Trace-Id`. Incoming values are
  ignored. `platform` also offers a way to run a block under a given trace ID. The
  engine stores the ID on each run and restores it for every step and event, so one
  ID follows a run across restarts.

### Authentication
ADR 0007. Spring Security, one user named `owner`, password from `APP_PASSWORD`,
hashed with BCrypt at startup. HTTP Basic, no server session. The app refuses to
start if the password is blank. Only health is open. CSRF protection stays on for
state-changing requests, because a browser resends Basic credentials by itself;
the token is issued as a cookie that a later React site can read back. The app
listens on the local machine only, so there is no TLS. Login is revisited in the
phase 2 RFC, with the site.

### Engine registration
ADR 0005. A module depends on `engine.api` and publishes workflow definitions as
Spring beans. The engine receives all of them by injection and never names a
module. At startup it rejects duplicate (name, version) pairs, empty step lists,
duplicate step names, and two versions of one name that both carry a schedule.

```java
package com.financeengine.engine.api;

public record WorkflowDefinition(
        String name,                 // "marketdata.nav-collection"
        int version,
        List<StepDefinition> steps,  // run in order
        Optional<Schedule> schedule,
        boolean aiRepairAllowed) {}  // false for anything holding private data

public record StepDefinition(String name, StepHandler handler, RetryPolicy retry, Duration timeout) {}
public record RetryPolicy(int maxAttempts, Duration initialBackoff, double multiplier, Duration maxBackoff) {}
public record Schedule(String cron, ZoneId zone) {}

@FunctionalInterface
public interface StepHandler {
    StepResult execute(StepContext context) throws Exception;
}

public record StepContext(UUID runId, String stepName, int attempt, String idempotencyKey, String inputJson) {}

/** writes: the step's database changes, run inside the engine's completion transaction. */
public record StepResult(String outputJson, List<NewEvent> events, Runnable writes) {}

public class PermanentStepException extends RuntimeException {}  // no retry

public interface WorkflowLauncher {
    /** Returns the existing run id if (workflowName, runKey) was already started. */
    UUID start(String workflowName, String runKey, String inputJson);
}
```

The first step's input is the run input; each later step's input is the previous
output. Workflows are linear; branching is not supported. JSON crosses the
interface as `String`, so the contract does not depend on a JSON library.

Phase 5 follows the same direction for repair: `engine.api` declares the advisor
interface and `ai` implements it. It is not defined now.

### Run and step states

| Run status | Meaning |
|---|---|
| `RUNNING` | has a step waiting or executing |
| `SUCCEEDED` | last step succeeded |
| `FAILED` | a step is `DEAD` |

| Step status | Meaning |
|---|---|
| `READY` | claimable once `available_at` has passed; also used while waiting to retry |
| `RUNNING` | leased to a worker |
| `SUCCEEDED` | done, output saved |
| `DEAD` | permanent error or attempts used up; this is the dead-letter queue |

Transitions: `READY -> RUNNING -> SUCCEEDED`; `RUNNING -> READY` on a retryable
failure or expired lease; `RUNNING -> DEAD`; `DEAD -> READY` only on a manual
requeue, which resets the attempt budget, sets the run to `RUNNING` and resumes
from that step. The next step's row is created when the previous one succeeds.
Compensation will add the run statuses `COMPENSATING` and `COMPENSATED`; status
columns are text so this needs no type change.

### Engine tables (outline; phase 1 writes the migrations)

| Table | Main columns | Constraint |
|---|---|---|
| `engine.workflow_run` | id, workflow_name, workflow_version, run_key, status, input, trace_id, timestamps | unique (workflow_name, run_key) |
| `engine.step_run` | id, run_id, step_name, seq, status, attempt, available_at, lease_owner, lease_token, lease_expires_at, input, output, last_error | unique (run_id, step_name) |
| `engine.step_attempt` | step_run_id, lease_token, attempt, worker_id, started_at, finished_at, outcome, error | unique (lease_token) |
| `engine.schedule` | workflow_name, next_fire_at | primary key (workflow_name) |
| `engine.outbox` | id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at, available_at, attempts, published_at, dead_at | primary key (id) |
| `engine.processed_event` | consumer, event_id, processed_at | primary key (consumer, event_id) |

The job queue is `step_run` itself; there is no separate queue table.

### Execution and idempotency
ADR 0008. Steps run at least once; their database effects happen once.

1. Claim, in a short transaction: pick a `READY` step with
   `FOR UPDATE SKIP LOCKED`, set `RUNNING`, a new `lease_token`, an expiry and
   `attempt + 1`.
2. Execute the handler outside any transaction, under the step's timeout. A
   heartbeat extends the lease while it runs, never past the timeout.
3. Complete, in one transaction: update the step only if it is still `RUNNING` with
   the same `lease_token`; then run `writes`, insert `events` into the outbox, and
   create the next step or finish the run. If the token no longer matches, nothing
   is applied.
4. A recovery task returns steps with expired leases to `READY`, or `DEAD` when
   attempts are used up.

Rules for handlers:
- do not write to the database in `execute`; put changes in `writes`
- `writes` uses upserts on natural keys (for NAVs: scheme and date)
- network calls set their own client timeouts, because Java cannot force a thread
  to stop
- calls with outside effects pass `idempotencyKey` (`runId:stepName`), which is the
  same across attempts
- data that fails checks is stored by the owning module as held for review; it
  never overwrites good data

### Scheduling and versions
- The scheduler starts a run with `run_key` set to the planned fire time and moves
  `next_fire_at` forward in the same transaction. A repeated tick cannot create a
  second run.
- After downtime, one run starts for the latest missed time. Earlier ones are
  skipped, not backfilled.
- A run keeps the workflow version it started with. If that version is no longer
  registered, its step goes to `DEAD` with that reason.
- On shutdown the engine stops claiming and waits for running steps; any left are
  recovered through lease expiry.

### Events

```java
public record NewEvent(String type, int version, String aggregateId, String payloadJson) {}
public record Event(UUID id, String type, int version, String aggregateId,
                    String payloadJson, String traceId, Instant occurredAt) {}

public interface EventHandler {
    String consumerName();
    String eventType();
    int eventVersion();
    void handle(Event event);
}
```

- Types are named `<module>.<thing-that-happened>`, for example
  `marketdata.nav-updated`, version 1. An incompatible payload change is a new
  version.
- The relay delivers in process. In one transaction it records
  `(consumer, event_id)` and calls the handler; a repeat is skipped. Each consumer
  is delivered and recorded separately.
- Failures retry with backoff; after the limit the row gets `dead_at`.
- Delivery order is not guaranteed; handlers must not depend on it.
- Phase 1 writes outbox rows. The relay is built with the first consumer, and the
  phase 2 RFC settles per-consumer retry state before then.

## Alternatives
- **One Maven module per application module:** the compiler would enforce
  boundaries, at the cost of seven build files. ArchUnit gives enough for one
  developer.
- **Spring Modulith:** covers boundaries and an event outbox, but the outbox is
  part of what this project sets out to build.
- **One Flyway history for all schemas:** less code, but version numbers collide
  across modules and a later split is harder.
- **Engine calls collectors directly:** simpler to read, but creates cycles.
- **Database role per module:** real enforcement, but needs several connection
  pools and breaks the single completion transaction.
- **No login, localhost only:** simplest, but any local page or process could call
  the API.
- **PostgreSQL in Docker, tests with Testcontainers:** a pinned server and a
  throwaway database per run, but too much RAM for this machine now.
- **A separate role for tests:** the database itself would keep tests out of
  `finance_engine`, at the cost of a second password. Not chosen; one role was
  decided.

## Trade-offs
- Boundaries are enforced by tests, not the compiler or the database.
- SQL is written by hand instead of generated by JPA.
- `writes` running in the engine's transaction relies on one shared database. A
  module split into a service would need its own idempotent consumer instead.
- Linear workflows only.
- Setup is manual, and the server's version and settings are not pinned.
- Test isolation from real data is enforced by test code, not database permissions.
- Only one test run at a time, and `mvn verify` needs the server running.

## Failure modes

| Failure | Result |
|---|---|
| Database down at startup | app fails to start; the owner starts it again |
| Role or database not created, wrong password | app fails to start with the server's error |
| Test connection is not `finance_engine_test` | tests fail before changing anything |
| Database down later | readiness reports down; engine work pauses and resumes |
| Migration fails | startup stops; nothing is served |
| Process killed during a step | lease expires, step runs again, writes applied once |
| Slow worker finishes after losing its lease | token mismatch, nothing applied |
| Laptop off at schedule time | one catch-up run |
| Port 8080 in use | app fails to start and says so |
| Missing password in `.env` | startup stops with a message naming the variable |

## Security
- Secrets only in `.env`; none in the repository or logs.
- The app is bound to `127.0.0.1`. Who can reach the database depends on the
  installed server's `listen_addresses` and `pg_hba.conf`, which the project does
  not manage.
- One database role, not a superuser, owns all schemas in both databases; accepted
  for a local single-user app. `CONNECT` is revoked from `PUBLIC`.
- `aiRepairAllowed` is false for workflows that carry portfolio data, so phase 5
  never sends their inputs or errors to a model.

## Testing
Phase 0:
- ArchUnit rules and the schema scan, each shown to fail on a wrong fixture
- on `finance_engine_test`: the application starts, all six schemas exist and
  `current_database()` is the test database
- the database name check rejects `finance_engine` (tested on the check itself,
  without connecting there)
- a row left in a scratch table is gone before the next test
- health is open and reports the database; other requests without login get 401
- blank `APP_PASSWORD` stops startup
- responses carry `X-Trace-Id` and the log line has the same ID
- manual check: `./mvnw spring-boot:run` reaches healthy on `finance_engine`

Phase 1 must additionally test: killing a worker mid-run, completion with a stale
lease token, a repeated schedule tick, and requeue of a dead step.

## Rollout
Before the database task, the owner creates the role and databases and fills `.env`.
Four tasks in `docs/plan.md` (0.1 to 0.4), done in order, each committed after
review. Task 0.5, the application container, is deferred. There is no deployed
system or data to migrate. After phase 0, the setup, build and run commands should
be documented.

## Open questions
Each has a proposal that awaits the owner's approval.

1. Password login, or local access without login? Proposed: password login.
2. When does the React site start? Proposed: phase 2; phase 1 is checked through
   the API and logs.
3. What happens after the laptop was off? Proposed: one catch-up run, provided the
   phase 1 RFC confirms that no days of NAVs are lost; otherwise it adds a
   backfill.
