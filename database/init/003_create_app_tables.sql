SET ROLE docshare_app;

CREATE TABLE IF NOT EXISTS app.users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username VARCHAR(80) NOT NULL,
    email VARCHAR(254),
    display_name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'DISABLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_users_username_ci
    ON app.users (lower(username));
CREATE UNIQUE INDEX IF NOT EXISTS ux_users_email_ci
    ON app.users (lower(email)) WHERE email IS NOT NULL;

CREATE TABLE IF NOT EXISTS app.groups (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(120) NOT NULL,
    created_by UUID NOT NULL REFERENCES app.users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_groups_creator_name_ci
    ON app.groups (created_by, lower(name));

CREATE TABLE IF NOT EXISTS app.storage_objects (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    object_type VARCHAR(16) NOT NULL
        CHECK (object_type IN ('FOLDER', 'DOCUMENT')),
    name VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255),
    content_type VARCHAR(150),
    byte_size BIGINT CHECK (byte_size IS NULL OR byte_size >= 0),
    storage_key VARCHAR(512) UNIQUE,
    created_by UUID NOT NULL REFERENCES app.users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (
        object_type = 'DOCUMENT'
        OR (original_filename IS NULL AND content_type IS NULL
            AND byte_size IS NULL AND storage_key IS NULL)
    )
);
CREATE INDEX IF NOT EXISTS ix_storage_objects_type
    ON app.storage_objects (object_type);
CREATE INDEX IF NOT EXISTS ix_storage_objects_created_by
    ON app.storage_objects (created_by);

CREATE TABLE IF NOT EXISTS app.login_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID REFERENCES app.users(id),
    login_identifier_hash VARCHAR(64) NOT NULL,
    source_ip INET,
    device_key_hash VARCHAR(64),
    succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_login_attempts_user_time
    ON app.login_attempts (user_id, attempted_at DESC);
CREATE INDEX IF NOT EXISTS ix_login_attempts_ip_time
    ON app.login_attempts (source_ip, attempted_at DESC);

CREATE TABLE IF NOT EXISTS app.security_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id UUID REFERENCES app.users(id),
    event_type VARCHAR(64) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_security_events_time
    ON app.security_events (created_at DESC);
CREATE INDEX IF NOT EXISTS ix_security_events_actor_time
    ON app.security_events (actor_user_id, created_at DESC);
