-- How many notes of the same reply failed the checks and were not kept (RFC 0006).
ALTER TABLE filings.report_note
    ADD COLUMN dropped integer NOT NULL DEFAULT 0 CHECK (dropped >= 0);
