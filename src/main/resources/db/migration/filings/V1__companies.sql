-- The companies the owner follows (RFC 0005).
CREATE TABLE filings.company (
    id       uuid PRIMARY KEY,
    name     text NOT NULL CHECK (btrim(name) <> ''),
    industry text NOT NULL CHECK (industry IN ('GENERAL', 'BANK', 'NBFC', 'INSURER')),
    status   text NOT NULL CHECK (status IN ('LISTED', 'SUSPENDED', 'DELISTED', 'MERGED')),
    symbol   text,
    note     text
);

CREATE TABLE filings.company_isin (
    company_id uuid NOT NULL REFERENCES filings.company (id),
    isin       text PRIMARY KEY CHECK (isin ~ '^[A-Z]{2}[A-Z0-9]{9}[0-9]$'),
    from_date  date
);

CREATE INDEX company_isin_company ON filings.company_isin (company_id);

-- A delisted or merged company keeps its row and its data: only its status changes.
CREATE FUNCTION filings.refuse_company_delete() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A company is never deleted: change its status instead';
END
$$;

CREATE TRIGGER company_never_deleted
    BEFORE DELETE ON filings.company
    FOR EACH ROW EXECUTE FUNCTION filings.refuse_company_delete();
