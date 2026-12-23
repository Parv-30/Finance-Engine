-- History completeness (RFC 0003). Every scheme is complete from full_from to covered_through.
-- For what was covered before this migration, only the last date is claimed.
ALTER TABLE marketdata.nav_coverage
    ADD COLUMN full_from date;

UPDATE marketdata.nav_coverage SET full_from = covered_through;

ALTER TABLE marketdata.nav_coverage
    ALTER COLUMN full_from SET NOT NULL;

-- The funds the owner holds. One is complete from history_from, or from full_from while that is
-- empty.
CREATE TABLE marketdata.followed_scheme (
    scheme_code  integer PRIMARY KEY,
    history_from date
);

-- The fund and date that an unreadable or zero row may leave without a price. They are kept apart
-- from scheme_code and nav_date, which record a conflict and stop a price being stored.
ALTER TABLE marketdata.nav_held
    ADD COLUMN gap_scheme_code integer,
    ADD COLUMN gap_date        date,
    ADD CHECK ((gap_scheme_code IS NULL) = (gap_date IS NULL));

CREATE INDEX nav_held_gap ON marketdata.nav_held (gap_scheme_code, gap_date)
    WHERE gap_scheme_code IS NOT NULL;

-- Rows held before this migration have only their line. The code is its first field and the date
-- its last; a line cut short, or without both, stays empty.
UPDATE marketdata.nav_held AS held
SET gap_scheme_code = parts.code::integer,
    gap_date = parts.day::date
FROM (SELECT id,
             btrim(fields[1], E' \t') AS code,
             btrim(fields[cardinality(fields)], E' \t') AS day
      FROM (SELECT id, string_to_array(raw_line, ';') AS fields
            FROM marketdata.nav_held
            WHERE reason IN ('wrong field count', 'NAV is not a decimal of zero or more',
                             'zero NAV after a real price')) AS lines) AS parts
WHERE held.id = parts.id
  -- CASE, so that only text shaped like a date is tried as one.
  AND CASE
          WHEN parts.code ~ '^[0-9]{1,9}$' AND parts.day ~ '^[0-9]{2}-[A-Za-z]{3}-[0-9]{4}$'
              THEN pg_input_is_valid(parts.day, 'date')
          ELSE false
      END;
