-- Conflicting prices (RFC 0002). Only held rows that record a conflict fill scheme_code and
-- nav_date, so rows held before this migration keep both empty.
ALTER TABLE marketdata.nav_held
    ADD COLUMN scheme_code integer,
    ADD COLUMN nav_date    date,
    ADD CHECK ((scheme_code IS NULL) = (nav_date IS NULL)),
    ADD FOREIGN KEY (file_sha256) REFERENCES marketdata.nav_file (sha256);

CREATE INDEX nav_held_conflict ON marketdata.nav_held (scheme_code, nav_date)
    WHERE scheme_code IS NOT NULL;

-- numeric orders NaN above every number, so the first check alone lets it through.
ALTER TABLE marketdata.nav
    ADD CHECK (nav > 0),
    ADD CHECK (nav <> 'NaN');
