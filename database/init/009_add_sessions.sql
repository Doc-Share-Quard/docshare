SET ROLE docshare_app;

CREATE TABLE IF NOT EXISTS app.sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app.users(id),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS app.refresh_tokens (
    token_hash BYTEA PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES app.sessions(id),
    used_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_refresh_current
    ON app.refresh_tokens(session_id) WHERE used_at IS NULL;
