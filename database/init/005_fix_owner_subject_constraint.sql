SET ROLE docshare_rebac;

ALTER TABLE authz.relationship_tuples
DROP CONSTRAINT IF EXISTS ck_relationship_tuple_shape;

ALTER TABLE authz.relationship_tuples
    ADD CONSTRAINT ck_relationship_tuple_shape CHECK (
        (
            relation = 'owner'
                AND object_type IN ('folder', 'document')
                AND subject_type = 'user'
            )
            OR
        (
            relation IN ('editor', 'viewer')
                AND object_type IN ('folder', 'document')
                AND subject_type IN ('user', 'group')
            )
            OR
        (
            relation = 'member'
                AND object_type = 'group'
                AND subject_type = 'user'
            )
            OR
        (
            relation = 'parent'
                AND object_type IN ('folder', 'document')
                AND subject_type = 'folder'
            )
        );
