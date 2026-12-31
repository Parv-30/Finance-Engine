-- Reading profiles (RFC 0007): how to read NAV files with one header line. Each is data with a fixed
-- set of values, stored when the owner approves a repair. Times come from the application clock.
CREATE TABLE marketdata.read_profile (
    id                       bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    layout                   text        NOT NULL CHECK (layout IN ('LATEST', 'HISTORY')),
    header_line              text        NOT NULL CHECK (length(header_line) BETWEEN 1 AND 500),
    separator                text        NOT NULL CHECK (separator IN (';', ',', '|', E'\t')),
    date_format              text        NOT NULL CHECK (date_format IN (
        'DD_MMM_YYYY', 'DD_MMM_YYYY_SLASH', 'DD_MMM_YYYY_SPACE', 'DD_MM_YYYY_DASH', 'DD_MM_YYYY_SLASH',
        'DD_MM_YYYY_DOT', 'ISO', 'YYYY_MM_DD_SLASH')),
    scheme_code_column       integer     NOT NULL CHECK (scheme_code_column > 0),
    isin_growth_column       integer     NOT NULL CHECK (isin_growth_column > 0),
    isin_reinvestment_column integer     NOT NULL CHECK (isin_reinvestment_column > 0),
    name_column              integer     NOT NULL CHECK (name_column > 0),
    plan_column              integer     NOT NULL CHECK (plan_column > 0),
    option_column            integer     NOT NULL CHECK (option_column > 0),
    nav_column               integer     NOT NULL CHECK (nav_column > 0),
    date_column              integer     NOT NULL CHECK (date_column > 0),
    -- The repair is in the engine's schema, so there is no foreign key.
    repair_id                uuid        NOT NULL,
    created_at               timestamptz NOT NULL,
    UNIQUE (layout, header_line)
);
