-- When the caller rejected the reply, so that it is not reused. The call still counts.
ALTER TABLE ai.model_call
    ADD COLUMN discarded_at timestamptz;
