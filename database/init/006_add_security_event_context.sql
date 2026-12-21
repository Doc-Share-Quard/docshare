SET ROLE docshare_app;

ALTER TABLE app.security_events
    ADD COLUMN IF NOT EXISTS target_type VARCHAR(16),
    ADD COLUMN IF NOT EXISTS target_id UUID,
    ADD COLUMN IF NOT EXISTS risk_score SMALLINT CHECK (risk_score BETWEEN 0 AND 105),
    ADD COLUMN IF NOT EXISTS reason_codes TEXT[] NOT NULL DEFAULT '{}';

CREATE INDEX IF NOT EXISTS ix_security_events_type_time
    ON app.security_events (event_type, created_at DESC);
