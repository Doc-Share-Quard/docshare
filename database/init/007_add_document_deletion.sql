SET ROLE docshare_app;

ALTER TABLE app.storage_objects
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;
