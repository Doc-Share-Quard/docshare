SET ROLE docshare_app;

ALTER TABLE app.storage_objects
    ADD COLUMN IF NOT EXISTS parent_folder_id UUID REFERENCES app.storage_objects(id),
    ADD COLUMN IF NOT EXISTS is_personal_root BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS ix_storage_objects_active_parent
    ON app.storage_objects (parent_folder_id)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_storage_objects_personal_root
    ON app.storage_objects (created_by)
    WHERE is_personal_root AND deleted_at IS NULL;
