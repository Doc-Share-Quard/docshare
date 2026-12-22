SET ROLE docshare_app;

ALTER TABLE app.login_attempts ADD COLUMN IF NOT EXISTS reason VARCHAR(64);
