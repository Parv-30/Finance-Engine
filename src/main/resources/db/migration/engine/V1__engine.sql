-- Engine tables (RFC 0002). Times come from the application clock, so none has a default.
-- JSON is text, so that it is kept exactly as given. Status columns are text with no check,
-- so that new statuses need no schema change.

CREATE TABLE engine.workflow_run (
    id               uuid        PRIMARY KEY,
    workflow_name    text        NOT NULL,
    workflow_version integer     NOT NULL,
    run_key          text        NOT NULL,
    status           text        NOT NULL,
    input            text        NOT NULL,
    trace_id         text        NOT NULL,
    created_at       timestamptz NOT NULL,
    finished_at      timestamptz,
    UNIQUE (workflow_name, run_key)
);

-- Also the job queue.
CREATE TABLE engine.step_run (
    id               uuid        PRIMARY KEY,
    run_id           uuid        NOT NULL REFERENCES engine.workflow_run (id),
    step_name        text        NOT NULL,
    seq              integer     NOT NULL,
    status           text        NOT NULL,
    attempt          integer     NOT NULL,
    available_at     timestamptz NOT NULL,
    lease_owner      text,
    lease_token      uuid,
    lease_expires_at timestamptz,
    input            text        NOT NULL,
    output           text,
    last_error       text,
    created_at       timestamptz NOT NULL,
    finished_at      timestamptz,
    UNIQUE (run_id, step_name)
);

CREATE INDEX step_run_status_available_at ON engine.step_run (status, available_at);

-- Attempt numbers repeat after a retry by the owner; only the lease token is unique.
CREATE TABLE engine.step_attempt (
    step_run_id uuid        NOT NULL REFERENCES engine.step_run (id),
    lease_token uuid        PRIMARY KEY,
    attempt     integer     NOT NULL,
    worker_id   text        NOT NULL,
    started_at  timestamptz NOT NULL,
    finished_at timestamptz,
    outcome     text,
    error       text
);

CREATE TABLE engine.outbox (
    id            uuid        PRIMARY KEY,
    event_type    text        NOT NULL,
    event_version integer     NOT NULL,
    aggregate_id  text        NOT NULL,
    payload       text        NOT NULL,
    trace_id      text        NOT NULL,
    occurred_at   timestamptz NOT NULL,
    available_at  timestamptz NOT NULL,
    attempts      integer     NOT NULL,
    published_at  timestamptz,
    dead_at       timestamptz
);
