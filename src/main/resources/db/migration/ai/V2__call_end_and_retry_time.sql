-- When the answer came, so that the pause after failures is timed from then, and until when the
-- service asked for no more calls. Both are null for calls recorded before this and for PENDING.
ALTER TABLE ai.model_call
    ADD COLUMN finished_at timestamptz,
    ADD COLUMN retry_at    timestamptz;
