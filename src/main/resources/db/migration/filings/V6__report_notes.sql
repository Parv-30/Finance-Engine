-- Risk notes quoted from a report by a language model and checked by code (RFC 0006).
CREATE TABLE filings.report_note (
    id             uuid PRIMARY KEY,
    document_id    uuid NOT NULL REFERENCES filings.document (id),
    topic          text NOT NULL CHECK (btrim(topic) <> ''),
    quote          text NOT NULL CHECK (btrim(quote) <> ''),
    page           integer NOT NULL CHECK (page > 0),
    summary        text NOT NULL CHECK (btrim(summary) <> ''),
    model          text NOT NULL,
    prompt_version text NOT NULL,
    created_at     timestamptz NOT NULL,
    UNIQUE (document_id, page, quote, prompt_version)
);
