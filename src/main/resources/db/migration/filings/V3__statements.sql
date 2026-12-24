-- Statements and their figures (RFC 0005). A revision is recorded once and never changed.
CREATE TABLE filings.statement (
    id            uuid PRIMARY KEY,
    company_id    uuid NOT NULL REFERENCES filings.company (id),
    period_end    date NOT NULL,
    months        integer NOT NULL CHECK (months > 0),
    basis         text NOT NULL CHECK (basis IN ('STANDALONE', 'CONSOLIDATED')),
    revision      integer NOT NULL CHECK (revision > 0),
    -- Null when the source does not say.
    audited       boolean,
    currency      text NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    unit_scale    numeric NOT NULL CHECK (unit_scale > 0),
    document_id   uuid NOT NULL REFERENCES filings.document (id),
    origin        text NOT NULL CHECK (origin IN ('XBRL', 'SHEET')),
    published_on  date,
    recorded_at   timestamptz NOT NULL,
    status        text NOT NULL CHECK (status IN ('ACCEPTED', 'HELD', 'REJECTED')),
    -- One reason a line; empty when nothing held it.
    hold_reasons  text NOT NULL,
    decision_note text,
    CONSTRAINT statement_revision_constraint UNIQUE (company_id, period_end, months, basis, revision)
);

CREATE INDEX statement_held ON filings.statement (recorded_at) WHERE status = 'HELD';

-- An item with no row is unknown; a zero is a row.
CREATE TABLE filings.figure (
    statement_id uuid NOT NULL REFERENCES filings.statement (id),
    item         text NOT NULL,
    value        numeric NOT NULL,
    page         integer CHECK (page > 0),
    tag          text,
    context      text,
    PRIMARY KEY (statement_id, item),
    CONSTRAINT figure_source_constraint CHECK (
        (page IS NOT NULL AND tag IS NULL AND context IS NULL)
        OR (page IS NULL AND tag IS NOT NULL AND context IS NOT NULL))
);

CREATE FUNCTION filings.refuse_recorded_change() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A recorded statement is never changed or deleted';
END
$$;

CREATE TRIGGER figure_never_changed
    BEFORE UPDATE OR DELETE ON filings.figure
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_recorded_change();

CREATE TRIGGER statement_never_deleted
    BEFORE DELETE ON filings.statement
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_recorded_change();

CREATE FUNCTION filings.refuse_acceptance_without_note() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Accepting a held statement needs a note';
END
$$;

CREATE TRIGGER statement_accepted_with_note
    BEFORE UPDATE ON filings.statement
    FOR EACH ROW
    WHEN (OLD.status = 'HELD' AND NEW.status = 'ACCEPTED' AND btrim(coalesce(NEW.decision_note, '')) = '')
    EXECUTE FUNCTION filings.refuse_acceptance_without_note();

-- A statement's figures are written by the transaction that wrote its row, and never added later.
CREATE FUNCTION filings.refuse_late_figure() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM filings.statement
            WHERE id = NEW.statement_id AND xmin::text = (txid_current() % 4294967296)::text) THEN
        RAISE EXCEPTION 'Figures are recorded only with their statement';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER figure_only_with_its_statement
    BEFORE INSERT ON filings.figure
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_late_figure();

-- The one change: the owner decides on a held statement, and nothing else of it moves.
CREATE TRIGGER statement_only_decided
    BEFORE UPDATE ON filings.statement
    FOR EACH ROW
    WHEN (OLD.status <> 'HELD'
        OR (to_jsonb(OLD) - 'status' - 'decision_note') IS DISTINCT FROM (to_jsonb(NEW) - 'status' - 'decision_note'))
    EXECUTE FUNCTION filings.refuse_recorded_change();
