package rebac

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"os"
	"testing"
	"time"

	"docshare-guard/rebac-go/internal/database"
)

func TestRepositoryIntegration(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}

	db, err := database.Open(dsn)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	defer db.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	if err := db.PingContext(ctx); err != nil {
		t.Fatalf("ping database: %v", err)
	}

	repo := NewRepository(db)

	objectID := newTestUUID(t)
	subjectID := newTestUUID(t)

	tuple := Tuple{
		ObjectType:  ObjectTypeDocument,
		ObjectID:    objectID,
		Relation:    RelationViewer,
		SubjectType: SubjectTypeUser,
		SubjectID:   subjectID,
	}

	// Удаляем тестовую запись, если она осталась после предыдущего запуска.
	defer func() {
		cleanupCtx, cleanupCancel := context.WithTimeout(
			context.Background(), 5*time.Second,
		)
		defer cleanupCancel()

		if _, err := repo.Delete(cleanupCtx, tuple); err != nil {
			t.Errorf("cleanup test relationship: %v", err)
		}
	}()

	// Добавление отношения.
	if err := repo.Add(ctx, tuple); err != nil {
		t.Fatalf("add relationship: %v", err)
	}

	// Повторное добавление не должно создавать дубликат.
	if err := repo.Add(ctx, tuple); err != nil {
		t.Fatalf("add duplicate relationship: %v", err)
	}

	// Поиск по объекту.
	byObject, err := repo.FindByObject(ctx, tuple.ObjectType, tuple.ObjectID)
	if err != nil {
		t.Fatalf("find by object: %v", err)
	}
	if len(byObject) != 1 {
		t.Fatalf("expected 1 relationship by object, got %d", len(byObject))
	}

	// Поиск по субъекту.
	bySubject, err := repo.FindBySubject(ctx, tuple.SubjectType, tuple.SubjectID)
	if err != nil {
		t.Fatalf("find by subject: %v", err)
	}
	if len(bySubject) != 1 {
		t.Fatalf("expected 1 relationship by subject, got %d", len(bySubject))
	}

	// Первое удаление должно удалить запись.
	deleted, err := repo.Delete(ctx, tuple)
	if err != nil {
		t.Fatalf("delete relationship: %v", err)
	}
	if !deleted {
		t.Fatal("expected relationship to be deleted")
	}

	// Повторное удаление не должно приводить к ошибке.
	deleted, err = repo.Delete(ctx, tuple)
	if err != nil {
		t.Fatalf("repeat delete: %v", err)
	}
	if deleted {
		t.Fatal("expected no relationship to be deleted on second attempt")
	}

	// Проверяем, что запись действительно отсутствует.
	remaining, err := repo.FindByObject(ctx, tuple.ObjectType, tuple.ObjectID)
	if err != nil {
		t.Fatalf("check deleted relationship: %v", err)
	}
	if len(remaining) != 0 {
		t.Fatalf("expected 0 relationships after deletion, got %d", len(remaining))
	}
}

func TestParentHierarchyWrites(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}
	db, err := database.Open(dsn)
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	repo := NewRepository(db)
	var added []Tuple
	defer func() { cleanupTuples(t, repo, added) }()
	parent := func(childID, parentID string) Tuple {
		return Tuple{ObjectTypeFolder, childID, RelationParent, SubjectTypeFolder, parentID}
	}
	add := func(tuple Tuple) {
		t.Helper()
		if err := repo.Add(ctx, tuple); err != nil {
			t.Fatalf("add valid parent: %v", err)
		}
		added = append(added, tuple)
	}

	root := newTestUUID(t)
	child := newTestUUID(t)
	add(parent(child, root))
	if err := repo.Add(ctx, parent(root, child)); !errors.Is(err, ErrInvalidHierarchy) {
		t.Fatalf("cyclic parent = %v, want invalid hierarchy", err)
	}
	if err := repo.Add(ctx, parent(child, root)); err != nil {
		t.Fatalf("repeat valid parent: %v", err)
	}

	leaf := child
	for depth := 1; depth < MaxTraversalDepth; depth++ {
		next := newTestUUID(t)
		add(parent(next, leaf))
		leaf = next
	}
	if err := repo.Add(ctx, parent(newTestUUID(t), leaf)); !errors.Is(err, ErrInvalidHierarchy) {
		t.Fatalf("parent beyond maximum depth = %v, want invalid hierarchy", err)
	}
	if err := repo.Add(ctx, parent(root, newTestUUID(t))); !errors.Is(err, ErrInvalidHierarchy) {
		t.Fatalf("parent extending existing descendants = %v, want invalid hierarchy", err)
	}
}

func newTestUUID(t *testing.T) string {
	t.Helper()

	var bytes [16]byte
	if _, err := rand.Read(bytes[:]); err != nil {
		t.Fatalf("generate test UUID: %v", err)
	}

	bytes[6] = (bytes[6] & 0x0f) | 0x40
	bytes[8] = (bytes[8] & 0x3f) | 0x80

	value := hex.EncodeToString(bytes[:])

	return fmt.Sprintf(
		"%s-%s-%s-%s-%s",
		value[:8], value[8:12], value[12:16],
		value[16:20], value[20:],
	)
}
