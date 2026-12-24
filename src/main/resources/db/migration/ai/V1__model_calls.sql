-- Every call to the model (RFC 0006). The text that was sent is not stored.
CREATE TABLE ai.model_call (
    id             uuid PRIMARY KEY,
    request_hash   text NOT NULL,
    purpose        text NOT NULL,
    model          text NOT NULL,
    prompt_version text NOT NULL,
    requested_at   timestamptz NOT NULL,
    -- PENDING from before the call is sent, so that it counts even if the process dies.
    outcome        text NOT NULL CHECK (outcome IN ('PENDING', 'OK', 'FAILED', 'REJECTED', 'RATE_LIMITED')),
    http_status    integer,
    input_tokens   integer,
    output_tokens  integer,
    reply          text,
    CHECK ((outcome = 'OK') = (reply IS NOT NULL))
);

CREATE INDEX model_call_requested ON ai.model_call (requested_at);
CREATE INDEX model_call_reply ON ai.model_call (request_hash, requested_at) WHERE outcome = 'OK';
