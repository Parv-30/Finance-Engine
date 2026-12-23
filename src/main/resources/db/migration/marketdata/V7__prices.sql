-- Share prices and corporate actions (RFC 0005). Times come from the application clock.
-- Imports only insert prices; only the owner accepting a held line replaces one, and price_change
-- keeps what was there. Original closes are kept; adjusted ones are worked out on read. "< 'Infinity'" also refuses NaN, which compares above every number.

CREATE TABLE marketdata.price (
    isin        text        NOT NULL,
    trade_date  date        NOT NULL,
    close       numeric     NOT NULL CHECK (close > 0 AND close < 'Infinity'),
    file_sha256 text        NOT NULL,
    line_number integer     NOT NULL,
    recorded_at timestamptz NOT NULL,
    PRIMARY KEY (isin, trade_date)
);

CREATE TABLE marketdata.price_held (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    file_sha256 text        NOT NULL,
    file_name   text        NOT NULL,
    line_number integer     NOT NULL,
    raw_line    text        NOT NULL,
    reason      text        NOT NULL,
    held_at     timestamptz NOT NULL,
    -- What accepting the line would store; all null for a line without a usable price.
    isin        text,
    trade_date  date,
    close       numeric     CHECK (close > 0 AND close < 'Infinity'),
    resolution  text        CHECK (resolution IN ('ACCEPTED', 'REJECTED')),
    resolved_at timestamptz,
    UNIQUE (file_sha256, line_number, reason),
    CHECK ((isin IS NULL) = (trade_date IS NULL) AND (isin IS NULL) = (close IS NULL)),
    CHECK ((resolution IS NULL) = (resolved_at IS NULL)),
    CHECK (resolution IS DISTINCT FROM 'ACCEPTED' OR isin IS NOT NULL)
);

CREATE INDEX price_held_key ON marketdata.price_held (isin, trade_date);

-- Every price the owner set by accepting a held line. Rows are only ever added.
CREATE TABLE marketdata.price_change (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    isin            text        NOT NULL,
    trade_date      date        NOT NULL,
    old_close       numeric,
    old_file_sha256 text,
    old_line_number integer,
    old_recorded_at timestamptz,
    new_close       numeric     NOT NULL CHECK (new_close > 0 AND new_close < 'Infinity'),
    held_id         bigint      NOT NULL REFERENCES marketdata.price_held (id),
    changed_at      timestamptz NOT NULL
);

CREATE INDEX price_change_key ON marketdata.price_change (isin, trade_date);

-- An action is cancelled, never deleted.
CREATE TABLE marketdata.corporate_action (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    isin         text        NOT NULL,
    ex_date      date        NOT NULL,
    kind         text        NOT NULL
        CHECK (kind IN ('SPLIT', 'BONUS', 'RIGHTS', 'MERGER', 'DEMERGER', 'DIVIDEND')),
    ratio_from   numeric     CHECK (ratio_from > 0 AND ratio_from < 'Infinity'),
    ratio_to     numeric     CHECK (ratio_to > 0 AND ratio_to < 'Infinity'),
    new_isin     text,
    factor       numeric     CHECK (factor > 0 AND factor < 'Infinity'),
    source_url   text        NOT NULL,
    recorded_at  timestamptz NOT NULL,
    cancelled_at timestamptz,
    CHECK ((kind IN ('SPLIT', 'BONUS')) = (ratio_from IS NOT NULL)),
    CHECK ((ratio_from IS NULL) = (ratio_to IS NULL)),
    CHECK (factor IS NULL OR kind IN ('RIGHTS', 'MERGER', 'DEMERGER'))
);

CREATE UNIQUE INDEX corporate_action_in_force
    ON marketdata.corporate_action (isin, ex_date, kind) WHERE cancelled_at IS NULL;
