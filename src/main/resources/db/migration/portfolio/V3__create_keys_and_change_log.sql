-- The key of each create request that added an entry, so that a request sent again adds nothing.
CREATE TABLE portfolio.create_request (
    request_key uuid PRIMARY KEY,
    -- No foreign key: it names a SIP or a transaction, and outlives a deleted one.
    entry_id    uuid NOT NULL,
    request     text NOT NULL,
    created_at  timestamptz NOT NULL
);

-- What was done to each SIP and transaction. Entries made before this have no earlier history.
CREATE TABLE portfolio.change_log (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id   uuid NOT NULL,
    entry_type text NOT NULL CHECK (entry_type IN ('SIP', 'TRANSACTION')),
    action     text NOT NULL CHECK (action IN ('CREATED', 'CHANGED', 'DELETED')),
    -- True for what the application did itself, such as working out units from a price.
    automatic  boolean NOT NULL,
    before     jsonb,
    after      jsonb,
    changed_at timestamptz NOT NULL,
    CHECK ((action = 'CREATED') = (before IS NULL)),
    CHECK ((action = 'DELETED') = (after IS NULL))
);

CREATE INDEX change_log_entry ON portfolio.change_log (entry_id, id);

CREATE FUNCTION portfolio.refuse_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'The change history is append-only';
END
$$;

CREATE TRIGGER change_log_append_only BEFORE UPDATE OR DELETE ON portfolio.change_log
    FOR EACH ROW EXECUTE FUNCTION portfolio.refuse_history_change();
