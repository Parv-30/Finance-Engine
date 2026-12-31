-- What NAV repair remembers of a changed header (RFC 0007), so that one header never costs more than
-- two model calls and a fix the owner turned down is not proposed again. The header is a line of the
-- public file.
CREATE TABLE marketdata.repair_header (
    layout      text      NOT NULL CHECK (layout IN ('LATEST', 'HISTORY')),
    header_line text      NOT NULL CHECK (length(header_line) BETWEEN 1 AND 500),
    calls       integer   NOT NULL CHECK (calls >= 0),
    -- Why the last reply could not be used, in the application's own words.
    fault       text,
    -- The column of each of the eight fields in a usable reply; empty without one.
    columns     integer[] NOT NULL CHECK (cardinality(columns) IN (0, 8)),
    rejected    boolean   NOT NULL,
    PRIMARY KEY (layout, header_line)
);
