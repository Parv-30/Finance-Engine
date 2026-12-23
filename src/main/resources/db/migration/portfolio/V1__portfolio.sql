-- The owner's SIPs and transactions (RFC 0003).
CREATE TABLE portfolio.sip (
    id           uuid PRIMARY KEY,
    scheme_code  integer NOT NULL,
    -- NaN sorts above every number, so the upper limit refuses it too.
    amount       numeric NOT NULL CHECK (amount > 0 AND amount < 1000000000),
    day_of_month integer NOT NULL CHECK (day_of_month BETWEEN 1 AND 31),
    start_date   date NOT NULL,
    end_date     date,
    created_at   timestamptz NOT NULL
);

CREATE TABLE portfolio.txn (
    id           uuid PRIMARY KEY,
    sip_id       uuid REFERENCES portfolio.sip (id),
    due_date     date,
    scheme_code  integer NOT NULL,
    kind         text NOT NULL CHECK (kind IN ('BUY', 'SELL')),
    trade_date   date NOT NULL,
    amount       numeric NOT NULL CHECK (amount > 0 AND amount < 1000000000),
    status       text NOT NULL CHECK (status IN ('PENDING', 'ALLOTTED', 'SKIPPED')),
    units        numeric CHECK (units >= 0 AND units <> 'NaN'),
    units_source text CHECK (units_source IN ('ENTERED', 'NAV')),
    nav          numeric,
    nav_date     date,
    created_at   timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL,
    UNIQUE (sip_id, due_date),
    CHECK ((sip_id IS NULL) = (due_date IS NULL)),
    CHECK ((units IS NULL) = (units_source IS NULL)),
    CHECK ((nav IS NULL) = (nav_date IS NULL)),
    CHECK ((units_source IS NOT DISTINCT FROM 'NAV') = (nav IS NOT NULL)),
    CHECK (status <> 'ALLOTTED' OR units IS NOT NULL),
    CHECK (status <> 'PENDING' OR units IS NULL),
    -- The units of a sell are always the owner's.
    CHECK (kind <> 'SELL' OR units_source IS NOT DISTINCT FROM 'ENTERED')
);
