-- What the owner says became of a SIP payment. Null until said.
ALTER TABLE portfolio.txn
    ADD COLUMN payment text CHECK (payment IN ('CONFIRMED', 'FAILED')),
    ADD CHECK (payment IS NULL OR sip_id IS NOT NULL),
    -- A failed payment is left out of every figure, as a skipped row is.
    ADD CHECK (payment IS DISTINCT FROM 'FAILED' OR status = 'SKIPPED'),
    ADD CHECK (payment IS DISTINCT FROM 'CONFIRMED' OR status <> 'SKIPPED');
