-- Event delivery (RFC 0003, ADR 0016): one row for each consumer of each published event.

CREATE TABLE engine.event_delivery (
    event_id     uuid        NOT NULL REFERENCES engine.outbox (id),
    consumer     text        NOT NULL,
    status       text        NOT NULL,
    attempts     integer     NOT NULL,
    available_at timestamptz NOT NULL,
    last_error   text,
    finished_at  timestamptz,
    PRIMARY KEY (event_id, consumer)
);

CREATE INDEX event_delivery_status_available_at ON engine.event_delivery (status, available_at);

CREATE INDEX step_attempt_step_run_id ON engine.step_attempt (step_run_id);

-- The relay looks for unpublished rows at every poll; published rows stay in the table.
CREATE INDEX outbox_unpublished ON engine.outbox (occurred_at) WHERE published_at IS NULL;
