-- Reload and backfill jobs (RFC 0003).

-- The version of the reader that produced each price. Prices stored before this column were read
-- by the first one.
ALTER TABLE marketdata.nav
    ADD COLUMN reader_version integer NOT NULL DEFAULT 1 CHECK (reader_version >= 1);

-- A load of such a file stores the prices of followed funds only.
ALTER TABLE marketdata.nav_file
    ADD COLUMN followed_only boolean NOT NULL DEFAULT false;

-- The stored files cover every date from files_from; while it is empty, from full_from.
ALTER TABLE marketdata.nav_coverage
    ADD COLUMN files_from date;

UPDATE marketdata.nav_coverage SET files_from = full_from;

-- A job is a chain of runs. sequence is the number of the run it is at. scheme_codes are the funds
-- followed when it began, so it shows what the owner holds.
CREATE TABLE marketdata.nav_job (
    id            uuid        PRIMARY KEY,
    kind          text        NOT NULL CHECK (kind IN ('RELOAD', 'BACKFILL')),
    status        text        NOT NULL CHECK (status IN ('RUNNING', 'FINISHED', 'CANCELLED')),
    target_from   date,
    cursor        date,
    scheme_codes  integer[]   NOT NULL,
    sequence      integer     NOT NULL CHECK (sequence >= 1),
    created_at    timestamptz NOT NULL,
    last_fetch_at timestamptz
);

-- At most one unfinished job of each kind.
CREATE UNIQUE INDEX nav_job_unfinished ON marketdata.nav_job (kind) WHERE status = 'RUNNING';
