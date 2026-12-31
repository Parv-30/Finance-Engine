-- Repair of dead steps (RFC 0007). Only adds, so that steps and runs already stored stay as they are.

ALTER TABLE engine.step_run ADD COLUMN exception_type text;

CREATE TABLE engine.repair (
    id            uuid        PRIMARY KEY,
    run_id        uuid        NOT NULL REFERENCES engine.workflow_run (id),
    workflow_name text        NOT NULL,
    step_name     text        NOT NULL,
    signature     text,
    status        text        NOT NULL,
    proposed_by   text,
    reason        text,
    patch         text,
    evidence      text,
    created_at    timestamptz NOT NULL,
    decided_at    timestamptz
);

-- One open proposal for each fault, and one automatic retry for each run.
CREATE UNIQUE INDEX repair_one_open_proposal ON engine.repair (workflow_name, signature)
    WHERE status = 'PROPOSED';
CREATE UNIQUE INDEX repair_one_retry_per_run ON engine.repair (run_id) WHERE status = 'RETRIED';

CREATE INDEX repair_created_at ON engine.repair (created_at);
