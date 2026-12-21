package rebac

import (
	"context"
	"os"
	"testing"
	"time"

	"docshare-guard/rebac-go/internal/database"
)

// Проверяет групповой доступ, наследование прав и немедленный отзыв отношений.
// Тест использует PostgreSQL из REBAC_TEST_DATABASE_URL.
func TestGroupAccessAndRevocationIntegration(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}

	db, err := database.Open(dsn)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	defer db.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()

	if err := db.PingContext(ctx); err != nil {
		t.Fatalf("ping database: %v", err)
	}

	repo := NewRepository(db)
	engine := NewEngine(repo)

	userID := newTestUUID(t)
	groupID := newTestUUID(t)

	folderID := newTestUUID(t)
	editorDocumentID := newTestUUID(t)
	viewerDocumentID := newTestUUID(t)

	tuples := []Tuple{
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
			ObjectID:    editorDocumentID,
			Relation:    RelationParent,
			SubjectType: SubjectTypeFolder,
			SubjectID:   folderID,
		},
		{
			ObjectType:  ObjectTypeDocument,
			ObjectID:    viewerDocumentID,
			Relation:    RelationViewer,
			SubjectType: SubjectTypeGroup,
			SubjectID:   groupID,
		},
	}

	var created []Tuple

	defer func() {
		cleanupTuples(t, repo, created)
	}()

	for _, tuple := range tuples {
		if err := repo.Add(ctx, tuple); err != nil {
			t.Fatalf("add relationship %s: %v", formatTuple(tuple), err)
		}
		created = append(created, tuple)
	}

	check := func(
		name string,
		objectID string,
		permission Permission,
		wantAllowed bool,
		wantReason string,
	) {
		t.Helper()

		result, err := engine.Check(
			ctx,
			userID,
			permission,
			ObjectTypeDocument,
			objectID,
		)
		if err != nil {
			t.Fatalf("%s: check permission: %v", name, err)
		}

		if result.Allowed != wantAllowed {
			t.Errorf(
				"%s: Allowed = %v, want %v; reason = %s",
				name,
				result.Allowed,
				wantAllowed,
				result.Reason,
			)
		}

		if result.Reason != wantReason {
			t.Errorf(
				"%s: Reason = %q, want %q",
				name,
				result.Reason,
				wantReason,
			)
		}
	}

	t.Run("group editor inherits edit access", func(t *testing.T) {
		check(
			"group editor inheritance",
			editorDocumentID,
			PermissionEdit,
			true,
			"INHERITED_GROUP_EDITOR",
		)
	})

	t.Run("group viewer grants read access only", func(t *testing.T) {
		check(
			"group viewer read",
			viewerDocumentID,
			PermissionRead,
			true,
			"DIRECT_GROUP_VIEWER",
		)

		check(
			"group viewer cannot edit",
			viewerDocumentID,
			PermissionEdit,
			false,
			"DIRECT_GROUP_VIEWER",
		)
	})

	t.Run("revoking membership immediately removes group access", func(t *testing.T) {
		membership := tuples[0]

		deleted, err := repo.Delete(ctx, membership)
		if err != nil {
			t.Fatalf("delete group membership: %v", err)
		}
		if !deleted {
			t.Fatal("expected group membership to be deleted")
		}

		// Проверяем повторным запросом к движку:
		// положительное решение не должно оставаться в кэше.
		check(
			"editor access after membership revocation",
			editorDocumentID,
			PermissionEdit,
			false,
			"NO_RELATION",
		)

		check(
			"viewer access after membership revocation",
			viewerDocumentID,
			PermissionRead,
			false,
			"NO_RELATION",
		)

		// Возвращаем членство, чтобы отдельно проверить отзыв самих прав группы.
		if err := repo.Add(ctx, membership); err != nil {
			t.Fatalf("restore group membership: %v", err)
		}
	})

	t.Run("revoking group editor immediately removes inherited access", func(t *testing.T) {
		editorGrant := tuples[1]

		deleted, err := repo.Delete(ctx, editorGrant)
		if err != nil {
			t.Fatalf("delete group editor grant: %v", err)
		}
		if !deleted {
			t.Fatal("expected group editor grant to be deleted")
		}

		check(
			"editor access after grant revocation",
			editorDocumentID,
			PermissionEdit,
			false,
			"NO_RELATION",
		)
	})

	t.Run("revoking group viewer immediately removes read access", func(t *testing.T) {
		viewerGrant := tuples[3]

		deleted, err := repo.Delete(ctx, viewerGrant)
		if err != nil {
			t.Fatalf("delete group viewer grant: %v", err)
		}
		if !deleted {
			t.Fatal("expected group viewer grant to be deleted")
		}

		check(
			"viewer access after grant revocation",
			viewerDocumentID,
			PermissionRead,
			false,
			"NO_RELATION",
		)
	})

	t.Run("repeated revocation is idempotent", func(t *testing.T) {
		deleted, err := repo.Delete(ctx, tuples[3])
		if err != nil {
			t.Fatalf("repeat delete group viewer grant: %v", err)
		}
		if deleted {
			t.Fatal("expected repeated delete to report no deleted row")
		}
	})
}
