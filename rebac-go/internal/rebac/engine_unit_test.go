package rebac

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"testing"
)

const (
	unitUserID   = "11111111-1111-4111-8111-111111111111"
	unitGroupID  = "22222222-2222-4222-8222-222222222222"
	unitDocID    = "33333333-3333-4333-8333-333333333333"
	unitFolderID = "44444444-4444-4444-8444-444444444444"
	unitParentID = "55555555-5555-4555-8555-555555555555"
)

var errFakeRepository = errors.New("fake repository error")

// fakeEngineRepository хранит отношения в памяти.
// PostgreSQL для этих тестов не используется.
type fakeEngineRepository struct {
	tuples []Tuple

	findByObjectErr  error
	findBySubjectErr error
}

func (r *fakeEngineRepository) FindByObject(
	ctx context.Context,
	objectType ObjectType,
	objectID string,
) ([]Tuple, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}

	if r.findByObjectErr != nil {
		return nil, r.findByObjectErr
	}

	var result []Tuple

	for _, tuple := range r.tuples {
		if tuple.ObjectType == objectType &&
			tuple.ObjectID == objectID {
			result = append(result, tuple)
		}
	}

	return result, nil
}

func (r *fakeEngineRepository) FindBySubject(
	ctx context.Context,
	subjectType SubjectType,
	subjectID string,
) ([]Tuple, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}

	if r.findBySubjectErr != nil {
		return nil, r.findBySubjectErr
	}

	var result []Tuple

	for _, tuple := range r.tuples {
		if tuple.SubjectType == subjectType &&
			tuple.SubjectID == subjectID {
			result = append(result, tuple)
		}
	}

	return result, nil
}

func newUnitEngine(tuples ...Tuple) *Engine {
	repository := &fakeEngineRepository{
		tuples: tuples,
	}
	return NewEngine(repository)
}

func unitTuple(
	objectType ObjectType,
	objectID string,
	relation Relation,
	subjectType SubjectType,
	subjectID string,
) Tuple {
	return Tuple{
		ObjectType:  objectType,
		ObjectID:    objectID,
		Relation:    relation,
		SubjectType: subjectType,
		SubjectID:   subjectID,
	}
}

func checkUnit(
	t *testing.T,
	engine *Engine,
	permission Permission,
) CheckResult {
	t.Helper()

	result, err := engine.Check(
		context.Background(),
		unitUserID,
		permission,
		ObjectTypeDocument,
		unitDocID,
	)
	if err != nil {
		t.Fatalf("Check returned unexpected error: %v", err)
	}

	return result
}

func TestEngineUnitDirectPermissions(t *testing.T) {
	tests := []struct {
		name       string
		relation   Relation
		permission Permission
		want       bool
		reason     string
	}{
		{
			name:       "owner can read",
			relation:   RelationOwner,
			permission: PermissionRead,
			want:       true,
			reason:     "DIRECT_OWNER",
		},
		{
			name:       "owner can edit",
			relation:   RelationOwner,
			permission: PermissionEdit,
			want:       true,
			reason:     "DIRECT_OWNER",
		},
		{
			name:       "owner can manage",
			relation:   RelationOwner,
			permission: PermissionManage,
			want:       true,
			reason:     "DIRECT_OWNER",
		},
		{
			name:       "editor can read",
			relation:   RelationEditor,
			permission: PermissionRead,
			want:       true,
			reason:     "DIRECT_EDITOR",
		},
		{
			name:       "editor can edit",
			relation:   RelationEditor,
			permission: PermissionEdit,
			want:       true,
			reason:     "DIRECT_EDITOR",
		},
		{
			name:       "editor cannot manage",
			relation:   RelationEditor,
			permission: PermissionManage,
			want:       false,
			reason:     "DIRECT_EDITOR",
		},
		{
			name:       "viewer can read",
			relation:   RelationViewer,
			permission: PermissionRead,
			want:       true,
			reason:     "DIRECT_VIEWER",
		},
		{
			name:       "viewer cannot edit",
			relation:   RelationViewer,
			permission: PermissionEdit,
			want:       false,
			reason:     "DIRECT_VIEWER",
		},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			engine := newUnitEngine(
				unitTuple(
					ObjectTypeDocument,
					unitDocID,
					test.relation,
					SubjectTypeUser,
					unitUserID,
				),
			)

			result := checkUnit(t, engine, test.permission)

			if result.Allowed != test.want {
				t.Fatalf("Allowed = %v, want %v", result.Allowed, test.want)
			}

			if result.Reason != test.reason {
				t.Fatalf("Reason = %q, want %q", result.Reason, test.reason)
			}
		})
	}
}

func TestEngineUnitNoRelation(t *testing.T) {
	engine := newUnitEngine()

	result := checkUnit(t, engine, PermissionRead)

	if result.Allowed {
		t.Fatal("expected access to be denied")
	}

	if result.Reason != "NO_RELATION" {
		t.Fatalf("Reason = %q, want NO_RELATION", result.Reason)
	}
}

func TestEngineUnitGroupAccess(t *testing.T) {
	membership := unitTuple(
		ObjectTypeGroup,
		unitGroupID,
		RelationMember,
		SubjectTypeUser,
		unitUserID,
	)

	editorGrant := unitTuple(
		ObjectTypeDocument,
		unitDocID,
		RelationEditor,
		SubjectTypeGroup,
		unitGroupID,
	)

	engine := newUnitEngine(membership, editorGrant)

	result := checkUnit(t, engine, PermissionEdit)

	if !result.Allowed {
		t.Fatal("expected group editor access to be allowed")
	}

	if result.Reason != "DIRECT_GROUP_EDITOR" {
		t.Fatalf("unexpected reason: %s", result.Reason)
	}

	if len(result.Trace) != 2 {
		t.Fatalf("trace length = %d, want 2", len(result.Trace))
	}

	if !strings.Contains(result.Trace[0], "#member@user:") {
		t.Fatalf("membership should be first in trace: %v", result.Trace)
	}

	if !strings.Contains(result.Trace[1], "#editor@group:") {
		t.Fatalf("group grant should be second in trace: %v", result.Trace)
	}
}

func TestEngineUnitGroupWithoutMembership(t *testing.T) {
	engine := newUnitEngine(
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationEditor,
			SubjectTypeGroup,
			unitGroupID,
		),
	)

	result := checkUnit(t, engine, PermissionRead)

	if result.Allowed {
		t.Fatal("user without group membership must not receive group access")
	}

	if result.Reason != "NO_RELATION" {
		t.Fatalf("Reason = %q, want NO_RELATION", result.Reason)
	}
}

func TestEngineUnitInheritedPermission(t *testing.T) {
	engine := newUnitEngine(
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationParent,
			SubjectTypeFolder,
			unitFolderID,
		),
		unitTuple(
			ObjectTypeFolder,
			unitFolderID,
			RelationViewer,
			SubjectTypeUser,
			unitUserID,
		),
	)

	result := checkUnit(t, engine, PermissionRead)

	if !result.Allowed {
		t.Fatal("expected inherited viewer access")
	}

	if result.Reason != "INHERITED_VIEWER" {
		t.Fatalf("Reason = %q, want INHERITED_VIEWER", result.Reason)
	}

	if len(result.Trace) != 2 {
		t.Fatalf("trace length = %d, want 2", len(result.Trace))
	}
}

func TestEngineUnitInheritedGroupEditor(t *testing.T) {
	engine := newUnitEngine(
		unitTuple(
			ObjectTypeGroup,
			unitGroupID,
			RelationMember,
			SubjectTypeUser,
			unitUserID,
		),
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationParent,
			SubjectTypeFolder,
			unitFolderID,
		),
		unitTuple(
			ObjectTypeFolder,
			unitFolderID,
			RelationEditor,
			SubjectTypeGroup,
			unitGroupID,
		),
	)

	result := checkUnit(t, engine, PermissionEdit)

	if !result.Allowed {
		t.Fatal("expected inherited group editor access")
	}

	if result.Reason != "INHERITED_GROUP_EDITOR" {
		t.Fatalf("unexpected reason: %s", result.Reason)
	}

	if len(result.Trace) != 3 {
		t.Fatalf("trace length = %d, want 3", len(result.Trace))
	}
}

func TestEngineUnitStrongestPermissionWins(t *testing.T) {
	engine := newUnitEngine(
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationViewer,
			SubjectTypeUser,
			unitUserID,
		),
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationEditor,
			SubjectTypeUser,
			unitUserID,
		),
	)

	result := checkUnit(t, engine, PermissionEdit)

	if !result.Allowed {
		t.Fatal("expected editor permission to win over viewer")
	}

	if result.Reason != "DIRECT_EDITOR" {
		t.Fatalf("Reason = %q, want DIRECT_EDITOR", result.Reason)
	}
}

func TestEngineUnitSharedAncestorIsNotCycle(t *testing.T) {
	// Два родителя ведут к одному общему предку.
	// Повторное посещение общего предка не должно считаться циклом.
	folderA := unitFolderID
	folderB := unitParentID
	commonAncestor := "66666666-6666-4666-8666-666666666666"

	engine := newUnitEngine(
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationParent,
			SubjectTypeFolder,
			folderA,
		),
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationParent,
			SubjectTypeFolder,
			folderB,
		),
		unitTuple(
			ObjectTypeFolder,
			folderA,
			RelationParent,
			SubjectTypeFolder,
			commonAncestor,
		),
		unitTuple(
			ObjectTypeFolder,
			folderB,
			RelationParent,
			SubjectTypeFolder,
			commonAncestor,
		),
		unitTuple(
			ObjectTypeFolder,
			commonAncestor,
			RelationViewer,
			SubjectTypeUser,
			unitUserID,
		),
	)

	result := checkUnit(t, engine, PermissionRead)

	if !result.Allowed {
		t.Fatalf("expected access through shared ancestor, got %s", result.Reason)
	}

	if result.Reason != "INHERITED_VIEWER" {
		t.Fatalf("unexpected reason: %s", result.Reason)
	}
}

func TestEngineUnitCycleFailsClosed(t *testing.T) {
	engine := newUnitEngine(
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationParent,
			SubjectTypeFolder,
			unitFolderID,
		),
		unitTuple(
			ObjectTypeFolder,
			unitFolderID,
			RelationParent,
			SubjectTypeFolder,
			unitFolderID,
		),
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationViewer,
			SubjectTypeUser,
			unitUserID,
		),
	)

	result := checkUnit(t, engine, PermissionRead)

	if result.Allowed {
		t.Fatal("cycle must cause access denial")
	}

	if result.Reason != "CYCLE_DETECTED" {
		t.Fatalf("Reason = %q, want CYCLE_DETECTED", result.Reason)
	}
}

func TestEngineUnitMaxDepthFailsClosed(t *testing.T) {
	tuples := make([]Tuple, 0, MaxTraversalDepth+2)

	firstFolder := unitFolderID
	currentFolder := firstFolder

	for i := 0; i <= MaxTraversalDepth; i++ {
		nextFolder := fmt.Sprintf(
			"77777777-7777-4777-8777-%012x",
			i+1,
		)

		objectType := ObjectTypeFolder
		objectID := currentFolder

		if i == 0 {
			objectType = ObjectTypeDocument
			objectID = unitDocID
		}

		tuples = append(
			tuples,
			unitTuple(
				objectType,
				objectID,
				RelationParent,
				SubjectTypeFolder,
				nextFolder,
			),
		)

		currentFolder = nextFolder
	}

	// Даже при наличии разрешающего отношения превышение глубины
	// должно приводить к DENY.
	tuples = append(
		tuples,
		unitTuple(
			ObjectTypeDocument,
			unitDocID,
			RelationViewer,
			SubjectTypeUser,
			unitUserID,
		),
	)

	engine := newUnitEngine(tuples...)

	result := checkUnit(t, engine, PermissionRead)

	if result.Allowed {
		t.Fatal("excessive traversal depth must cause access denial")
	}

	if result.Reason != "MAX_DEPTH_EXCEEDED" {
		t.Fatalf("Reason = %q, want MAX_DEPTH_EXCEEDED", result.Reason)
	}
}

func TestEngineUnitRepositoryErrors(t *testing.T) {
	t.Run("FindBySubject error", func(t *testing.T) {
		repository := &fakeEngineRepository{
			findBySubjectErr: errFakeRepository,
		}
		engine := NewEngine(repository)

		_, err := engine.Check(
			context.Background(),
			unitUserID,
			PermissionRead,
			ObjectTypeDocument,
			unitDocID,
		)

		if !errors.Is(err, errFakeRepository) {
			t.Fatalf("expected repository error, got %v", err)
		}
	})

	t.Run("FindByObject error", func(t *testing.T) {
		repository := &fakeEngineRepository{
			findByObjectErr: errFakeRepository,
		}
		engine := NewEngine(repository)

		_, err := engine.Check(
			context.Background(),
			unitUserID,
			PermissionRead,
			ObjectTypeDocument,
			unitDocID,
		)

		if !errors.Is(err, errFakeRepository) {
			t.Fatalf("expected repository error, got %v", err)
		}
	})
}

func TestEngineUnitInvalidArguments(t *testing.T) {
	engine := newUnitEngine()

	tests := []struct {
		name       string
		userID     string
		permission Permission
		objectType ObjectType
		objectID   string
	}{
		{
			name:       "invalid user UUID",
			userID:     "invalid",
			permission: PermissionRead,
			objectType: ObjectTypeDocument,
			objectID:   unitDocID,
		},
		{
			name:       "invalid object UUID",
			userID:     unitUserID,
			permission: PermissionRead,
			objectType: ObjectTypeDocument,
			objectID:   "invalid",
		},
		{
			name:       "invalid permission",
			userID:     unitUserID,
			permission: "delete",
			objectType: ObjectTypeDocument,
			objectID:   unitDocID,
		},
		{
			name:       "invalid object type",
			userID:     unitUserID,
			permission: PermissionRead,
			objectType: ObjectTypeGroup,
			objectID:   unitDocID,
		},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			_, err := engine.Check(
				context.Background(),
				test.userID,
				test.permission,
				test.objectType,
				test.objectID,
			)

			if err == nil {
				t.Fatal("expected validation error")
			}
		})
	}
}

func TestEngineUnitCancelledContext(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()

	engine := newUnitEngine()

	_, err := engine.Check(
		ctx,
		unitUserID,
		PermissionRead,
		ObjectTypeDocument,
		unitDocID,
	)

	if !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled, got %v", err)
	}
}
