package rebac

import (
	"context"
	"fmt"
	"os"
	"sort"
	"testing"
	"time"

	"docshare-guard/rebac-go/internal/database"
)

func TestPerformanceNFR01(t *testing.T) {
	dsn := os.Getenv("REBAC_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("REBAC_TEST_DATABASE_URL is not set")
	}

	db, err := database.Open(dsn)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	defer db.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Minute)
	defer cancel()

	if err := db.PingContext(ctx); err != nil {
		t.Fatalf("ping database: %v", err)
	}

	repository := NewRepository(db)
	engine := NewEngine(repository)

	// Уникальные идентификаторы изолируют тестовые записи
	// от всех существующих данных.
	userID := newTestUUID(t)
	documentID := newTestUUID(t)
	groupID := newTestUUID(t)

	const (
		graphSize    = 10000
		bulkRows     = graphSize - 1
		warmupCount  = 20
		measureCount = 500
		maxP95       = 100 * time.Millisecond
	)

	// Все массовые тестовые отношения используют уникальный
	// groupID. Они не дают доступа проверяемому пользователю.
	// Это позволяет измерить Check на графе из 10 000 записей,
	// не заставляя его загружать 10 000 разрешений пользователя.
	_, err = db.ExecContext(
		ctx,
		`
		INSERT INTO authz.relationship_tuples (
			object_type,
			object_id,
			relation,
			subject_type,
			subject_id
		)
		SELECT
			'document',
			gen_random_uuid(),
			'viewer',
			'group',
			$1::uuid
		FROM generate_series(1, $2)
		`,
		groupID,
		bulkRows,
	)
	if err != nil {
		t.Fatalf("create bulk test relationships: %v", err)
	}

	targetTuple := Tuple{
		ObjectType:  ObjectTypeDocument,
		ObjectID:    documentID,
		Relation:    RelationOwner,
		SubjectType: SubjectTypeUser,
		SubjectID:   userID,
	}

	if err := repository.Add(ctx, targetTuple); err != nil {
		t.Fatalf("create target relationship: %v", err)
	}

	// Удаляем исключительно записи этого теста.
	defer func() {
		cleanupCtx, cleanupCancel := context.WithTimeout(
			context.Background(),
			15*time.Second,
		)
		defer cleanupCancel()

		_, cleanupErr := db.ExecContext(
			cleanupCtx,
			`
			DELETE FROM authz.relationship_tuples
			WHERE subject_type = 'group'
			  AND subject_id = $1::uuid
			`,
			groupID,
		)
		if cleanupErr != nil {
			t.Errorf("cleanup bulk test relationships: %v", cleanupErr)
		}

		if _, cleanupErr := repository.Delete(cleanupCtx, targetTuple); cleanupErr != nil {
			t.Errorf("cleanup target relationship: %v", cleanupErr)
		}
	}()

	// Убеждаемся, что в таблице действительно 10 000 записей,
	// включая контрольное разрешение.
	var actualCount int
	err = db.QueryRowContext(
		ctx,
		`
		SELECT COUNT(*)
		FROM authz.relationship_tuples
		WHERE subject_id = $1::uuid
		   OR (
				subject_type = 'group'
				AND subject_id = $2::uuid
		   )
		`,
		userID,
		groupID,
	).Scan(&actualCount)
	if err != nil {
		t.Fatalf("count test relationships: %v", err)
	}

	if actualCount != graphSize {
		t.Fatalf("graph size = %d, want %d", actualCount, graphSize)
	}

	check := func() error {
		result, err := engine.Check(
			ctx,
			userID,
			PermissionRead,
			ObjectTypeDocument,
			documentID,
		)
		if err != nil {
			return err
		}
		if !result.Allowed {
			return fmt.Errorf(
				"expected access to be allowed, reason: %s",
				result.Reason,
			)
		}
		return nil
	}

	// Прогрев: не включаем первые запросы в измерения.
	for i := 0; i < warmupCount; i++ {
		if err := check(); err != nil {
			t.Fatalf("warmup check %d: %v", i+1, err)
		}
	}

	durations := make([]time.Duration, 0, measureCount)

	for i := 0; i < measureCount; i++ {
		start := time.Now()

		if err := check(); err != nil {
			t.Fatalf("measured check %d: %v", i+1, err)
		}

		durations = append(durations, time.Since(start))
	}

	sort.Slice(durations, func(i, j int) bool {
		return durations[i] < durations[j]
	})

	percentile := func(p float64) time.Duration {
		index := int(float64(len(durations))*p+0.999999) - 1
		if index < 0 {
			index = 0
		}
		if index >= len(durations) {
			index = len(durations) - 1
		}
		return durations[index]
	}

	var total time.Duration
	for _, duration := range durations {
		total += duration
	}

	average := total / time.Duration(len(durations))
	p50 := percentile(0.50)
	p95 := percentile(0.95)
	p99 := percentile(0.99)
	minimum := durations[0]
	maximum := durations[len(durations)-1]

	t.Log("========== ReBAC NFR-01 ==========")
	t.Logf("Graph relationships: %d", graphSize)
	t.Logf("Measured checks:     %d", measureCount)
	t.Logf("Warmup checks:       %d", warmupCount)
	t.Logf("Minimum:             %s", minimum)
	t.Logf("Average:             %s", average)
	t.Logf("p50:                 %s", p50)
	t.Logf("p95:                 %s", p95)
	t.Logf("p99:                 %s", p99)
	t.Logf("Maximum:             %s", maximum)
	t.Logf("Required p95:        <= %s", maxP95)
	t.Log("==================================")

	if p95 > maxP95 {
		t.Errorf(
			"NFR-01 FAILED: p95 = %s, required <= %s",
			p95,
			maxP95,
		)
	} else {
		t.Logf("NFR-01 PASSED: p95 = %s", p95)
	}
}
