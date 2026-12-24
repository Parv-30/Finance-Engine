-- Automatic acceptance of statements read from PDFs (RFC 0006).

-- What each read gave, kept as evidence whether or not it made a statement.
CREATE TABLE filings.reading (
    read_id        uuid PRIMARY KEY REFERENCES filings.doc_read (id),
    reader_version text NOT NULL,
    unit_scale     numeric NOT NULL CHECK (unit_scale > 0),
    -- False where the owner gave the pages: their basis is then not confirmed.
    pages_found    boolean NOT NULL,
    -- True where the reader reported no problem.
    clean          boolean NOT NULL
);

CREATE TABLE filings.reading_figure (
    read_id  uuid NOT NULL REFERENCES filings.reading (read_id),
    item     text NOT NULL,
    value    numeric NOT NULL,
    previous numeric,
    page     integer NOT NULL CHECK (page > 0),
    -- Both readings gave the same, for both years.
    agreed   boolean NOT NULL,
    -- Inside a balance sheet section sum that holds.
    summed   boolean NOT NULL,
    PRIMARY KEY (read_id, item)
);

-- What tells a page from another, to know a copy of it in another file. One mark a line.
CREATE TABLE filings.reading_page (
    read_id uuid NOT NULL REFERENCES filings.reading (read_id),
    page    integer NOT NULL CHECK (page > 0),
    lines   text NOT NULL,
    figures text NOT NULL,
    PRIMARY KEY (read_id, page)
);

-- As with a statement's figures: written by the transaction that wrote their reading, never later.
CREATE FUNCTION filings.refuse_late_reading_part() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM filings.reading
            WHERE read_id = NEW.read_id AND xmin::text = (txid_current() % 4294967296)::text) THEN
        RAISE EXCEPTION 'Figures and pages are recorded only with their reading';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER reading_figure_only_with_its_reading
    BEFORE INSERT ON filings.reading_figure
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_late_reading_part();

CREATE TRIGGER reading_page_only_with_its_reading
    BEFORE INSERT ON filings.reading_page
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_late_reading_part();

CREATE TRIGGER reading_page_never_changed
    BEFORE UPDATE OR DELETE ON filings.reading_page
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_recorded_change();

CREATE TRIGGER reading_never_changed
    BEFORE UPDATE OR DELETE ON filings.reading
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_recorded_change();

CREATE TRIGGER reading_figure_never_changed
    BEFORE UPDATE OR DELETE ON filings.reading_figure
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_recorded_change();

-- Only a statement read from a PDF is accepted by checks, and only with its evidence.
ALTER TABLE filings.statement
    ADD CONSTRAINT statement_checked_constraint CHECK (accepted_by IS DISTINCT FROM 'CHECKS'
        OR (origin = 'PDF' AND btrim(coalesce(evidence, '')) <> ''));

-- A held statement says nothing of who accepted it, and none is inserted as accepted by anyone.
ALTER TABLE filings.statement
    ADD CONSTRAINT statement_accepter_constraint
        CHECK (accepted_by IS NULL OR status IN ('ACCEPTED', 'REJECTED')),
    ADD CONSTRAINT statement_evidence_constraint
        CHECK (evidence IS NULL OR accepted_by IS NOT DISTINCT FROM 'CHECKS');

CREATE FUNCTION filings.refuse_inserted_acceptance() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Who accepted a statement is written only when it is accepted';
END
$$;

CREATE TRIGGER statement_not_inserted_accepted_by
    BEFORE INSERT ON filings.statement
    FOR EACH ROW
    WHEN (NEW.accepted_by IS NOT NULL OR NEW.evidence IS NOT NULL)
    EXECUTE FUNCTION filings.refuse_inserted_acceptance();

-- The owner accepts with a note; the checks accept with evidence instead.
DROP TRIGGER statement_accepted_with_note ON filings.statement;
CREATE TRIGGER statement_accepted_with_note
    BEFORE UPDATE ON filings.statement
    FOR EACH ROW
    WHEN (OLD.status = 'HELD' AND NEW.status = 'ACCEPTED' AND btrim(coalesce(NEW.decision_note, '')) = ''
        AND NEW.accepted_by IS DISTINCT FROM 'CHECKS')
    EXECUTE FUNCTION filings.refuse_acceptance_without_note();

-- A held statement is decided once. One accepted by checks may also be rejected by the owner.
DROP TRIGGER statement_only_decided ON filings.statement;
CREATE TRIGGER statement_only_decided
    BEFORE UPDATE ON filings.statement
    FOR EACH ROW
    WHEN (NOT (
        (OLD.status = 'HELD'
            AND (to_jsonb(OLD) - 'status' - 'decision_note' - 'accepted_by' - 'evidence')
                IS NOT DISTINCT FROM (to_jsonb(NEW) - 'status' - 'decision_note' - 'accepted_by' - 'evidence')
            -- Who accepted and on what are written by the acceptance itself and by nothing else.
            AND (NEW.status = 'ACCEPTED' OR (NEW.accepted_by IS NOT DISTINCT FROM OLD.accepted_by
                AND NEW.evidence IS NOT DISTINCT FROM OLD.evidence)))
        OR (OLD.status = 'ACCEPTED' AND OLD.accepted_by IS NOT DISTINCT FROM 'CHECKS' AND NEW.status = 'REJECTED'
            AND (to_jsonb(OLD) - 'status' - 'decision_note')
                IS NOT DISTINCT FROM (to_jsonb(NEW) - 'status' - 'decision_note'))))
    EXECUTE FUNCTION filings.refuse_recorded_change();
