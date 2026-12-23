-- Screening rules and saved shortlists (RFC 0005).
CREATE TABLE research.rule_set (
    id         uuid PRIMARY KEY,
    name       text NOT NULL CHECK (btrim(name) <> ''),
    body       jsonb NOT NULL,
    created_at timestamptz NOT NULL
);

CREATE TABLE research.shortlist (
    id                uuid PRIMARY KEY,
    -- Tells apart shortlists saved at the same instant.
    position          bigint GENERATED ALWAYS AS IDENTITY,
    name              text NOT NULL CHECK (btrim(name) <> ''),
    as_of             date NOT NULL,
    scorecard_version text NOT NULL,
    rules             jsonb NOT NULL,
    created_at        timestamptz NOT NULL
);

-- company_id is a filings company. There is no foreign key: the schemas are kept apart, and the
-- entry carries its own copy of everything it shows.
CREATE TABLE research.shortlist_entry (
    shortlist_id uuid NOT NULL REFERENCES research.shortlist (id),
    -- The order within a list, as screened.
    position     bigint GENERATED ALWAYS AS IDENTITY,
    company_id   uuid NOT NULL,
    company_name text NOT NULL,
    outcome      text NOT NULL CHECK (outcome IN ('PASSED', 'FAILED', 'NOT_JUDGED')),
    rank         integer CHECK (rank > 0),
    detail       jsonb NOT NULL,
    PRIMARY KEY (shortlist_id, company_id),
    CHECK ((outcome = 'PASSED') = (rank IS NOT NULL))
);

-- A saved shortlist is the record to judge later.
CREATE FUNCTION research.refuse_snapshot_change() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A saved shortlist is never changed';
END
$$;

CREATE TRIGGER shortlist_never_changed
    BEFORE UPDATE OR DELETE ON research.shortlist
    FOR EACH ROW EXECUTE FUNCTION research.refuse_snapshot_change();

CREATE TRIGGER shortlist_entry_never_changed
    BEFORE UPDATE OR DELETE ON research.shortlist_entry
    FOR EACH ROW EXECUTE FUNCTION research.refuse_snapshot_change();
