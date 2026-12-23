-- NAV tables (RFC 0002). Times come from the application clock, so none has a default.
-- NAVs are inserted only, never updated (ADR 0012). nav is unbounded numeric, so that a value
-- keeps every digit the source gave.

CREATE TABLE marketdata.nav_file (
    sha256     text        PRIMARY KEY,
    source     text        NOT NULL,
    url        text        NOT NULL,
    path       text        NOT NULL,
    size_bytes bigint      NOT NULL,
    fetched_at timestamptz NOT NULL
);

CREATE TABLE marketdata.nav_scheme (
    scheme_code       integer PRIMARY KEY,
    isin_growth       text,
    isin_reinvestment text,
    name              text    NOT NULL,
    plan              text,
    option_name       text,
    latest_nav_date   date    NOT NULL
);

CREATE TABLE marketdata.nav (
    scheme_code integer NOT NULL REFERENCES marketdata.nav_scheme (scheme_code),
    nav_date    date    NOT NULL,
    nav         numeric NOT NULL,
    file_sha256 text    NOT NULL REFERENCES marketdata.nav_file (sha256),
    line_number integer NOT NULL,
    PRIMARY KEY (scheme_code, nav_date)
);

-- The same line held for the same reason is kept once, however many files repeat it.
CREATE TABLE marketdata.nav_held (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    file_sha256 text        NOT NULL,
    line_number integer     NOT NULL,
    raw_line    text        NOT NULL,
    reason      text        NOT NULL,
    held_at     timestamptz NOT NULL,
    UNIQUE (reason, raw_line)
);

-- One row at most.
CREATE TABLE marketdata.nav_coverage (
    id              integer PRIMARY KEY CHECK (id = 1),
    covered_through date    NOT NULL
);
