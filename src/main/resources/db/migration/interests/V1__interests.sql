-- What the owner is interested in (RFC 0008). Activity says what the owner is curious about, so it
-- is treated like portfolio data.
CREATE TABLE interests.activity (
    -- Also tells apart, in order, activities of the same instant.
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind            text NOT NULL CHECK (kind IN
            ('HINT', 'OPENED', 'SAVED', 'UNSAVED', 'DISMISSED', 'UNDISMISSED', 'SHORTLISTED')),
    item_type       text CHECK (item_type IN ('COMPANY', 'FUND')),
    -- A company UUID or a scheme code. No foreign key: the schemas are kept apart.
    item_id         text,
    -- Only for a hint.
    topic           text,
    at              timestamptz NOT NULL,
    day             date NOT NULL,
    source_event_id uuid,
    CHECK (CASE WHEN kind = 'HINT'
            THEN topic IS NOT NULL AND item_type IS NULL AND item_id IS NULL
            ELSE topic IS NULL AND item_type IS NOT NULL AND item_id IS NOT NULL END),
    CHECK ((kind = 'SHORTLISTED') = (source_event_id IS NOT NULL)),
    CHECK (kind <> 'SHORTLISTED' OR item_type = 'COMPANY'),
    -- A repeated event adds nothing.
    UNIQUE (source_event_id, item_id)
);

CREATE UNIQUE INDEX activity_opened_once_a_day ON interests.activity (item_type, item_id, day)
    WHERE kind = 'OPENED';

CREATE TABLE interests.interest (
    topic    text PRIMARY KEY,
    strength numeric NOT NULL CHECK (strength >= 0),
    as_of    timestamptz NOT NULL
);

-- The owner's changes to the tags of the seed file.
CREATE TABLE interests.company_topic (
    company_id uuid NOT NULL,
    topic      text NOT NULL,
    change     text NOT NULL CHECK (change IN ('ADDED', 'REMOVED')),
    PRIMARY KEY (company_id, topic)
);

CREATE TABLE interests.state (
    only_row boolean PRIMARY KEY DEFAULT true CHECK (only_row),
    revision bigint NOT NULL,
    reset_at timestamptz
);
