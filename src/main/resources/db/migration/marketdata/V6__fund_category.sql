-- Fund history and top funds (RFC 0004). Additions only.

-- The scheme heading of the latest files, such as "Open Ended Schemes(Equity Scheme - ...)".
ALTER TABLE marketdata.nav_scheme
    ADD COLUMN category text;

-- A load of such a file also stores the prices of Direct Growth funds.
ALTER TABLE marketdata.nav_file
    ADD COLUMN direct_growth_too boolean NOT NULL DEFAULT false;

-- Which funds a job stores the prices of.
ALTER TABLE marketdata.nav_job
    ADD COLUMN scope text NOT NULL DEFAULT 'HELD' CHECK (scope IN ('HELD', 'DIRECT_GROWTH'));
