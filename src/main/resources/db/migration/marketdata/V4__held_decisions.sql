-- Accepting and rejecting held rows (RFC 0003, ADR 0017).
ALTER TABLE marketdata.nav_held
    ADD COLUMN resolution  text CHECK (resolution IN ('ACCEPTED', 'REJECTED')),
    ADD COLUMN resolved_at timestamptz,
    ADD CHECK ((resolution IS NULL) = (resolved_at IS NULL));

-- Every price the owner set by accepting a row. A load ignores a value shown here as replaced.
CREATE TABLE marketdata.nav_change (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scheme_code integer     NOT NULL,
    nav_date    date        NOT NULL,
    old_nav     numeric,
    new_nav     numeric     NOT NULL CHECK (new_nav > 0 AND new_nav <> 'NaN'),
    held_id     bigint      NOT NULL REFERENCES marketdata.nav_held (id),
    changed_at  timestamptz NOT NULL
);

CREATE INDEX nav_change_key ON marketdata.nav_change (scheme_code, nav_date);
