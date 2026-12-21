package rebac

import (
	"context"
	"os"
	"testing"
	"time"

	"docshare-guard/rebac-go/internal/database"
)

func TestEngineIntegration(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}

	db, err := database.Open(dsn)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	defer db.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()

	if err := db.PingContext(ctx); err != nil {
		t.Fatalf("ping database: %v", err)
	}

	repo := NewRepository(db)
	engine := NewEngine(repo)

	userID := newTestUUID(t)
	ownerID := newTestUUID(t)
	editorID := newTestUUID(t)
	viewerID := newTestUUID(t)
	groupID := newTestUUID(t)
	folderID := newTestUUID(t)
	documentID := newTestUUID(t)

	tuples := []Tuple{
		{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    documentID,
			Relation:    RelationOwner,
			SubjectType: SubjectTypeUser,
			SubjectID:   ownerID,
		},
		{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    documentID,
			Relation:    RelationEditor,
			SubjectType: SubjectTypeUser,
			SubjectID:   editorID,
		},
		{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    documentID,
			Relation:    RelationViewer,
			SubjectType: SubjectTypeUser,
			SubjectID:   viewerID,
		},
		{
			ObjectType:  ObjectTypeGroup,
			ObjectID:    groupID,
			Relation:    RelationMember,
			SubjectType: SubjectTypeUser,
			SubjectID:   userID,
		},
		{
			ObjectType:  ObjectTypeFolder,
			ObjectID:    folderID,
			Relation:    RelationEditor,
			SubjectType: SubjectTypeGroup,
			SubjectID:   groupID,
		},
		{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    documentID,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderID,
		},
	}

	defer cleanupTuples(t, repo, tuples)

	for i, tuple := range tuples {
		if err := repo.Add(ctx, tuple); err != nil {
			t.Fatalf("add tuple %d: %v", i, err)
		}
	}

	tests := []struct {
		name        string
		userID      string
		permission  Permission
		wantAllowed bool
		wantReason  string
	}{
		{
			name:        "owner can manage document",
			userID:      ownerID,
			permission:  PermissionManage,
			wantAllowed: true,
			wantReason:  "DIRECT_OWNER",
		},
		{
			name:        "editor can edit document",
			userID:      editorID,
			permission:  PermissionEdit,
			wantAllowed: true,
			wantReason:  "DIRECT_EDITOR",
		},
		{
			name:        "viewer can read document",
			userID:      viewerID,
			permission:  PermissionRead,
			wantAllowed: true,
			wantReason:  "DIRECT_VIEWER",
		},
		{
			name:        "viewer cannot edit document",
			userID:      viewerID,
			permission:  PermissionEdit,
			wantAllowed: false,
			wantReason:  "DIRECT_VIEWER",
		},
		{
			name:        "group editor inherits access from parent folder",
			userID:      userID,
			permission:  PermissionEdit,
			wantAllowed: true,
			wantReason:  "INHERITED_GROUP_EDITOR",
		},
		{
			name:        "user without relationships is denied",
			userID:      newTestUUID(t),
			permission:  PermissionRead,
			wantAllowed: false,
			wantReason:  "NO_RELATION",
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			result, err := engine.Check(
				ctx,
				tt.userID,
				tt.permission,
				ObjectTypeDocument,
				documentID,
			)
			if err != nil {
				t.Fatalf("check permission: %v", err)
			}

			if result.Allowed != tt.wantAllowed {
				t.Errorf(
					"Allowed = %v, want %v; reason = %s",
					result.Allowed,
					tt.wantAllowed,
					result.Reason,
				)
			}

			if result.Reason != tt.wantReason {
				t.Errorf(
					"Reason = %q, want %q",
					result.Reason,
					tt.wantReason,
				)
			}

			if tt.name == "group editor inherits access from parent folder" {
				expectedTrace := []string{
					"group:" + groupID + "#member@user:" + userID,
					"folder:" + folderID + "#editor@group:" + groupID,
					"document:" + documentID + "#parent@folder:" + folderID,
				}

				if len(result.Trace) != len(expectedTrace) {
					t.Fatalf(
						"Trace length = %d, want %d; trace = %v",
						len(result.Trace),
						len(expectedTrace),
						result.Trace,
					)
				}

				for i := range expectedTrace {
					if result.Trace[i] != expectedTrace[i] {
						t.Errorf(
							"Trace[%d] = %q, want %q",
							i,
							result.Trace[i],
							expectedTrace[i],
						)
					}
				}
			}
		})
	}
}

func TestEngineTraversalLimits(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}

	db, err := database.Open(dsn)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	defer db.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()

	if err := db.PingContext(ctx); err != nil {
		t.Fatalf("ping database: %v", err)
	}

	repo := NewRepository(db)
	engine := NewEngine(repo)

	userID := newTestUUID(t)
	documentID := newTestUUID(t)
	folderA := newTestUUID(t)
	folderB := newTestUUID(t)

	var tuples []Tuple

	addTuple := func(tuple Tuple) {
		t.Helper()

		// Seed existing database rows directly to verify the engine's read-side protection.
		if err := insertTuple(ctx, db, tuple); err != nil {
			t.Fatalf("add tuple: %v", err)
		}

		tuples = append(tuples, tuple)
	}

	defer func() {
		cleanupTuples(t, repo, tuples)
	}()

	t.Run("cycle is denied", func(t *testing.T) {
		addTuple(Tuple{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    documentID,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderA,
		})

		addTuple(Tuple{
			ObjectType:  ObjectTypeFolder,
			ObjectID:    folderA,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderB,
		})

		addTuple(Tuple{
			ObjectType:  ObjectTypeFolder,
			ObjectID:    folderB,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderA,
		})

		addTuple(Tuple{
			ObjectType:  ObjectTypeFolder,
			ObjectID:    folderB,
			Relation:    RelationViewer,
			SubjectType: SubjectTypeUser,
			SubjectID:   userID,
		})

		result, err := engine.Check(
			ctx,
			userID,
			PermissionRead,
			ObjectTypeDocument,
			documentID,
		)
		if err != nil {
			t.Fatalf("check permission: %v", err)
		}

		if result.Allowed {
			t.Fatal("expected access to be denied for cyclic graph")
		}

		if result.Reason != "CYCLE_DETECTED" {
			t.Errorf(
				"Reason = %q, want CYCLE_DETECTED",
				result.Reason,
			)
		}
	})

	t.Run("maximum depth is enforced", func(t *testing.T) {
		deepUserID := newTestUUID(t)
		deepDocumentID := newTestUUID(t)

		const folderCount = 33
		folderIDs := make([]string, folderCount)

		for i := range folderIDs {
			folderIDs[i] = newTestUUID(t)
		}

		addTuple(Tuple{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    deepDocumentID,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderIDs[0],
		})

		for i := 0; i < folderCount-1; i++ {
			addTuple(Tuple{
				ObjectType:  ObjectTypeFolder,
				ObjectID:    folderIDs[i],
				Relation:    RelationParent,
				SubjectType: SubjectTypeFolder,
				SubjectID:   folderIDs[i+1],
			})
		}

		addTuple(Tuple{
			ObjectType:  ObjectTypeFolder,
			ObjectID:    folderIDs[folderCount-1],
			Relation:    RelationViewer,
			SubjectType: SubjectTypeUser,
			SubjectID:   deepUserID,
		})

		result, err := engine.Check(
			ctx,
			deepUserID,
			PermissionRead,
			ObjectTypeDocument,
			deepDocumentID,
		)
		if err != nil {
			t.Fatalf("check permission: %v", err)
		}

		if result.Allowed {
			t.Fatal("expected access to be denied after maximum depth")
		}

		if result.Reason != "MAX_DEPTH_EXCEEDED" {
			t.Errorf(
				"Reason = %q, want MAX_DEPTH_EXCEEDED",
				result.Reason,
			)
		}
	})
}

// cleanupTuples removes only relationships created by the current test.
func cleanupTuples(t *testing.T, repo *Repository, tuples []Tuple) {
	t.Helper()

	ctx, cancel := context.WithTimeout(
		context.Background(),
		5*time.Second,
	)
	defer cancel()

	for i := len(tuples) - 1; i >= 0; i-- {
		if _, err := repo.Delete(ctx, tuples[i]); err != nil {
			t.Errorf("cleanup tuple %d: %v", i, err)
		}
	}
}
