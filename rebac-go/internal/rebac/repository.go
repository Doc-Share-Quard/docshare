package rebac

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
)

// ErrInvalidHierarchy indicates that adding a parent would invalidate the folder graph.
var ErrInvalidHierarchy = errors.New("invalid folder hierarchy")

var (
	ErrHierarchyCycle    = fmt.Errorf("%w: %s", ErrInvalidHierarchy, ReasonCycleDetected)
	ErrHierarchyMaxDepth = fmt.Errorf("%w: %s", ErrInvalidHierarchy, ReasonMaxDepthExceeded)
)

// Repository предоставляет доступ к отношениям ReBAC в PostgreSQL.
type Repository struct {
	db *sql.DB
}

// NewRepository создаёт репозиторий отношений.
func NewRepository(db *sql.DB) *Repository {
	return &Repository{db: db}
}

// Add сохраняет отношение.
// Повторное добавление того же tuple не создаёт дубликат.
func (r *Repository) Add(ctx context.Context, tuple Tuple) error {
	if err := tuple.Validate(); err != nil {
		return fmt.Errorf("invalid relationship tuple: %w", err)
	}
	if tuple.Relation != RelationParent {
		return insertTuple(ctx, r.db, tuple)
	}

	tx, err := r.db.BeginTx(ctx, &sql.TxOptions{Isolation: sql.LevelReadCommitted})
	if err != nil {
		return fmt.Errorf("start folder hierarchy update: %w", err)
	}
	defer tx.Rollback()

	// Serialize parent additions across Go processes so each sees earlier committed links.
	const folderHierarchyLock int64 = 1481506289
	if _, err := tx.ExecContext(ctx, "SELECT pg_advisory_xact_lock($1)", folderHierarchyLock); err != nil {
		return fmt.Errorf("lock folder hierarchy: %w", err)
	}
	if err := validateParent(ctx, tx, tuple); err != nil {
		return err
	}
	if err := insertTuple(ctx, tx, tuple); err != nil {
		return err
	}
	return tx.Commit()
}

func validateParent(ctx context.Context, tx *sql.Tx, tuple Tuple) error {
	const query = `
		WITH RECURSIVE ancestors(id, depth) AS (
			SELECT $1::uuid, 0
			UNION
			SELECT parent.subject_id, ancestors.depth + 1
			FROM ancestors
			JOIN authz.relationship_tuples parent ON parent.object_id = ancestors.id
				AND parent.object_type = 'folder' AND parent.relation = 'parent'
			WHERE ancestors.depth < $4
		), descendants(type, id, depth) AS (
			SELECT $2::varchar, $3::uuid, 0
			UNION
			SELECT child.object_type, child.object_id, descendants.depth + 1
			FROM descendants
			JOIN authz.relationship_tuples child ON child.subject_id = descendants.id
				AND child.subject_type = 'folder' AND child.relation = 'parent'
			WHERE descendants.type = 'folder' AND descendants.depth < $4
		)
		SELECT $2 = 'folder' AND EXISTS (SELECT 1 FROM ancestors WHERE id = $3),
			(SELECT max(depth) FROM ancestors) + 1 + (SELECT max(depth) FROM descendants)
	`
	var cycle bool
	var depth int
	if err := tx.QueryRowContext(ctx, query, tuple.SubjectID, tuple.ObjectType,
		tuple.ObjectID, MaxTraversalDepth).Scan(&cycle, &depth); err != nil {
		return fmt.Errorf("check folder hierarchy: %w", err)
	}
	if cycle {
		return ErrHierarchyCycle
	}
	if depth > MaxTraversalDepth {
		return ErrHierarchyMaxDepth
	}
	return nil
}

func insertTuple(ctx context.Context, executor interface {
	ExecContext(context.Context, string, ...any) (sql.Result, error)
}, tuple Tuple) error {
	const query = `
		INSERT INTO authz.relationship_tuples (
			object_type,
			object_id,
			relation,
			subject_type,
			subject_id
		)
		VALUES ($1, $2, $3, $4, $5)
		ON CONFLICT (
			object_type,
			object_id,
			relation,
			subject_type,
			subject_id
		) DO NOTHING
	`

	_, err := executor.ExecContext(
		ctx,
		query,
		tuple.ObjectType,
		tuple.ObjectID,
		tuple.Relation,
		tuple.SubjectType,
		tuple.SubjectID,
	)
	if err != nil {
		return fmt.Errorf("add relationship: %w", err)
	}

	return nil
}

// Delete удаляет конкретное отношение.
// Возвращает true, если запись действительно была удалена.
func (r *Repository) Delete(ctx context.Context, tuple Tuple) (bool, error) {
	if err := tuple.Validate(); err != nil {
		return false, fmt.Errorf("invalid relationship tuple: %w", err)
	}

	const query = `
		DELETE FROM authz.relationship_tuples
		WHERE object_type = $1
		  AND object_id = $2
		  AND relation = $3
		  AND subject_type = $4
		  AND subject_id = $5
	`

	result, err := r.db.ExecContext(
		ctx,
		query,
		tuple.ObjectType,
		tuple.ObjectID,
		tuple.Relation,
		tuple.SubjectType,
		tuple.SubjectID,
	)
	if err != nil {
		return false, fmt.Errorf("delete relationship: %w", err)
	}

	rowsAffected, err := result.RowsAffected()
	if err != nil {
		return false, fmt.Errorf("get deleted relationship count: %w", err)
	}

	return rowsAffected > 0, nil
}

// FindByObject возвращает все отношения указанного объекта.
func (r *Repository) FindByObject(
	ctx context.Context,
	objectType ObjectType,
	objectID string,
) ([]Tuple, error) {
	if !isFolderOrDocument(objectType) && objectType != ObjectTypeGroup {
		return nil, fmt.Errorf("invalid object type: %s", objectType)
	}
	if !isValidUUID(objectID) {
		return nil, fmt.Errorf("invalid object_id")
	}

	const query = `
		SELECT object_type, object_id, relation, subject_type, subject_id
		FROM authz.relationship_tuples
		WHERE object_type = $1 AND object_id = $2
		ORDER BY relation, subject_type, subject_id
	`

	rows, err := r.db.QueryContext(ctx, query, objectType, objectID)
	if err != nil {
		return nil, fmt.Errorf("find relationships by object: %w", err)
	}
	defer rows.Close()

	var tuples []Tuple

	for rows.Next() {
		var tuple Tuple

		if err := rows.Scan(
			&tuple.ObjectType,
			&tuple.ObjectID,
			&tuple.Relation,
			&tuple.SubjectType,
			&tuple.SubjectID,
		); err != nil {
			return nil, fmt.Errorf("scan relationship: %w", err)
		}

		tuples = append(tuples, tuple)
	}

	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate relationships: %w", err)
	}

	return tuples, nil
}

// FindBySubject возвращает все отношения, в которых субъектом
// является указанный пользователь, группа или папка.
func (r *Repository) FindBySubject(
	ctx context.Context,
	subjectType SubjectType,
	subjectID string,
) ([]Tuple, error) {
	if subjectType != SubjectTypeUser &&
		subjectType != SubjectTypeGroup &&
		subjectType != SubjectTypeFolder {
		return nil, fmt.Errorf("invalid subject type: %s", subjectType)
	}
	if !isValidUUID(subjectID) {
		return nil, fmt.Errorf("invalid subject_id")
	}

	const query = `
		SELECT object_type, object_id, relation, subject_type, subject_id
		FROM authz.relationship_tuples
		WHERE subject_type = $1 AND subject_id = $2
		ORDER BY object_type, object_id, relation
	`

	rows, err := r.db.QueryContext(ctx, query, subjectType, subjectID)
	if err != nil {
		return nil, fmt.Errorf("find relationships by subject: %w", err)
	}
	defer rows.Close()

	var tuples []Tuple

	for rows.Next() {
		var tuple Tuple

		if err := rows.Scan(
			&tuple.ObjectType,
			&tuple.ObjectID,
			&tuple.Relation,
			&tuple.SubjectType,
			&tuple.SubjectID,
		); err != nil {
			return nil, fmt.Errorf("scan relationship: %w", err)
		}

		tuples = append(tuples, tuple)
	}

	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate relationships: %w", err)
	}

	return tuples, nil
}
