-- Explanations written by a language model from code's figures and scores (RFC 0006).
-- company_id is a filings company; there is no foreign key, as the schemas are kept apart.
CREATE TABLE research.explanation (
    id             uuid PRIMARY KEY,
    company_id     uuid NOT NULL,
    as_of          date NOT NULL,
    facts_hash     text NOT NULL,
    text           text NOT NULL CHECK (btrim(text) <> ''),
    model          text NOT NULL,
    prompt_version text NOT NULL,
    created_at     timestamptz NOT NULL,
    UNIQUE (company_id, facts_hash, prompt_version)
);

CREATE INDEX explanation_latest ON research.explanation (company_id, created_at);
