-- Reading statements from PDFs (RFC 0006).
CREATE TABLE filings.doc_read (
    id             uuid PRIMARY KEY,
    document_id    uuid NOT NULL REFERENCES filings.document (id),
    period_end     date NOT NULL,
    basis          text NOT NULL CHECK (basis IN ('STANDALONE', 'CONSOLIDATED')),
    -- Given or found; both null while they are still to be found.
    balance_pages  text,
    profit_pages   text,
    status         text NOT NULL
        CHECK (status IN ('QUEUED', 'READ', 'HELD', 'COMPARED', 'UNCHANGED', 'NOTHING', 'FAILED')),
    -- One a line.
    problems       text NOT NULL DEFAULT '',
    reader_version text,
    run_id         uuid,
    created_at     timestamptz NOT NULL
);

-- One read may be unfinished at a time.
CREATE UNIQUE INDEX doc_read_unfinished ON filings.doc_read ((true)) WHERE status IN ('QUEUED', 'READ');

CREATE TABLE filings.read_line (
    read_id        uuid NOT NULL REFERENCES filings.doc_read (id),
    line_no        integer NOT NULL CHECK (line_no > 0),
    -- Null for a line with figures that no label matched.
    item           text,
    part           text NOT NULL CHECK (part IN ('BALANCE_SHEET', 'PROFIT_AND_LOSS')),
    page           integer NOT NULL CHECK (page > 0),
    line_text      text NOT NULL,
    current_token  text,
    previous_token text,
    value          numeric,
    unit_scale     numeric CHECK (unit_scale > 0),
    problem        text,
    PRIMARY KEY (read_id, line_no)
);

ALTER TABLE filings.statement DROP CONSTRAINT statement_origin_check;
ALTER TABLE filings.statement
    ADD CONSTRAINT statement_origin_check CHECK (origin IN ('XBRL', 'SHEET', 'PDF')),
    ADD COLUMN read_id uuid REFERENCES filings.doc_read (id),
    ADD COLUMN accepted_by text CHECK (accepted_by IN ('CHECKS', 'OWNER')),
    ADD COLUMN evidence text,
    ADD CONSTRAINT statement_read_constraint CHECK ((origin = 'PDF') = (read_id IS NOT NULL));

CREATE UNIQUE INDEX statement_read ON filings.statement (read_id);

-- A decision now also records who accepted; nothing else of a statement moves.
DROP TRIGGER statement_only_decided ON filings.statement;
CREATE TRIGGER statement_only_decided
    BEFORE UPDATE ON filings.statement
    FOR EACH ROW
    WHEN (OLD.status <> 'HELD'
        OR (to_jsonb(OLD) - 'status' - 'decision_note' - 'accepted_by')
            IS DISTINCT FROM (to_jsonb(NEW) - 'status' - 'decision_note' - 'accepted_by'))
    EXECUTE FUNCTION filings.refuse_recorded_change();
