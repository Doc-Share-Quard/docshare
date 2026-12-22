SET ROLE docshare_app;

CREATE TABLE IF NOT EXISTS app.telegram_bindings (
    user_id UUID PRIMARY KEY REFERENCES app.users(id),
    onboarding_hash BYTEA UNIQUE,
    link_hash BYTEA UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    telegram_id BIGINT UNIQUE CHECK (telegram_id > 0),
    CHECK ((telegram_id IS NULL AND onboarding_hash IS NOT NULL)
        OR (telegram_id IS NOT NULL AND onboarding_hash IS NULL AND link_hash IS NULL))
);
