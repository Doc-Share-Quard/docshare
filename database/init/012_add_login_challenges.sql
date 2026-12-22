SET ROLE docshare_app;

CREATE TABLE IF NOT EXISTS app.login_challenges (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL UNIQUE REFERENCES app.login_attempts(id),
    telegram_id BIGINT NOT NULL CHECK (telegram_id > 0),
    control_number SMALLINT NOT NULL CHECK (control_number BETWEEN 10 AND 99),
    browser_hash BYTEA NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (state IN ('PENDING','CONFIRMED','REJECTED','EXPIRED','CONSUMED','UNDELIVERED','REPLAY'))
);
