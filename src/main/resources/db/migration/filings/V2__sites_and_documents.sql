-- The site register and the documents (RFC 0005).
CREATE TABLE filings.site (
    company_id       uuid PRIMARY KEY REFERENCES filings.company (id),
    listing_url      text NOT NULL CHECK (listing_url LIKE 'https://%'),
    -- Host names separated by single spaces.
    document_hosts   text NOT NULL,
    terms_url        text,
    terms_read_on    date,
    terms_note       text,
    verdict          text CHECK (verdict IN ('ALLOWED', 'UNCLEAR', 'FORBIDDEN')),
    risk_accepted_on date,
    state            text NOT NULL CHECK (state IN ('ACTIVE', 'BLOCKED')),
    blocked_reason   text,
    -- Terms that were not read do not allow anything.
    CHECK (verdict IS DISTINCT FROM 'ALLOWED' OR (terms_url IS NOT NULL AND terms_read_on IS NOT NULL)),
    CHECK (risk_accepted_on IS NULL OR verdict IS NOT DISTINCT FROM 'UNCLEAR')
);

CREATE TABLE filings.document (
    id            uuid PRIMARY KEY,
    company_id    uuid NOT NULL REFERENCES filings.company (id),
    sha256        text CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    source        text NOT NULL CHECK (source IN ('SITE', 'INBOX')),
    url           text,
    original_name text NOT NULL,
    kind          text NOT NULL CHECK (kind IN ('UNKNOWN', 'ANNUAL_REPORT', 'FINANCIAL_RESULTS', 'OTHER')),
    status        text NOT NULL CHECK (status IN ('LISTED', 'STORED')),
    published_on  date,
    first_seen_at timestamptz NOT NULL,
    stored_at     timestamptz,
    -- The last failed attempt to fetch it, which puts it behind the untried ones.
    tried_at      timestamptz,
    problem       text,
    CHECK ((status = 'STORED') = (sha256 IS NOT NULL)),
    CHECK ((status = 'STORED') = (stored_at IS NOT NULL)),
    CHECK ((source = 'SITE') = (url IS NOT NULL))
);

-- What keeps a repeated or interrupted run from listing or storing a document twice.
CREATE UNIQUE INDEX document_address ON filings.document (company_id, url);
CREATE UNIQUE INDEX document_inbox_content ON filings.document (company_id, sha256) WHERE source = 'INBOX';
CREATE INDEX document_content ON filings.document (company_id, sha256);
