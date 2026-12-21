SET ROLE docshare_rebac;

CREATE TABLE IF NOT EXISTS authz.relationship_tuples (
                                                         id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                                         object_type VARCHAR(16) NOT NULL,
    object_id UUID NOT NULL,
    relation VARCHAR(24) NOT NULL,
    subject_type VARCHAR(16) NOT NULL,
    subject_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_relationship_tuple_shape CHECK (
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
    ),

    CONSTRAINT ux_relationship_tuple UNIQUE
(object_type, object_id, relation, subject_type, subject_id)
    );

CREATE INDEX IF NOT EXISTS ix_relationships_object_relation
    ON authz.relationship_tuples (object_type, object_id, relation);

CREATE INDEX IF NOT EXISTS ix_relationships_subject_relation
    ON authz.relationship_tuples (subject_type, subject_id, relation);
