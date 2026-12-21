package httpserver

import (
	"bytes"
	"encoding/json"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"docshare-guard/rebac-go/internal/rebac"
)

func TestHierarchyDiagnostics(t *testing.T) {
	var logged bytes.Buffer
	previous := slog.Default()
	slog.SetDefault(slog.New(slog.NewJSONHandler(&logged, nil)))
	t.Cleanup(func() { slog.SetDefault(previous) })

	tests := []struct {
		reason string
		err    error
	}{
		{rebac.ReasonCycleDetected, rebac.ErrHierarchyCycle},
		{rebac.ReasonMaxDepthExceeded, rebac.ErrHierarchyMaxDepth},
	}
	for _, tt := range tests {
		t.Run(tt.reason, func(t *testing.T) {
			logged.Reset()
			check := NewCheckHandler(&fakeCheckEngine{result: rebac.CheckResult{Reason: tt.reason}})
			recorder := httptest.NewRecorder()
			check.Check(recorder, httptest.NewRequest(http.MethodPost, "/v1/check", strings.NewReader(validCheckBody)))
			var decision rebac.CheckResult
			if err := json.Unmarshal(recorder.Body.Bytes(), &decision); err != nil {
				t.Fatal(err)
			}
			if recorder.Code != http.StatusOK || decision.Allowed || decision.Reason != tt.reason {
				t.Fatalf("check returned %d and %+v", recorder.Code, decision)
			}
			assertHierarchyLog(t, logged.Bytes(), "check", tt.reason)

			logged.Reset()
			add := NewRelationshipHandler(&fakeRelationshipRepository{err: tt.err})
			recorder = httptest.NewRecorder()
			request := httptest.NewRequest(http.MethodPost, "/v1/relationships", strings.NewReader(`{
				"object_type":"folder",
				"object_id":"550e8400-e29b-41d4-a716-446655440000",
				"relation":"parent",
				"subject_type":"folder",
				"subject_id":"123e4567-e89b-12d3-a456-426614174000"
			}`))
			add.Add(recorder, request)
			if recorder.Code != http.StatusConflict {
				t.Fatalf("parent write returned %d", recorder.Code)
			}
			assertHierarchyLog(t, logged.Bytes(), "add_parent", tt.reason)
		})
	}
}

func assertHierarchyLog(t *testing.T, data []byte, operation, reason string) {
	t.Helper()
	var event struct {
		Operation string `json:"operation"`
		Reason    string `json:"reason"`
		MaxDepth  int    `json:"max_depth"`
	}
	if err := json.Unmarshal(data, &event); err != nil {
		t.Fatal(err)
	}
	if event.Operation != operation || event.Reason != reason || event.MaxDepth != rebac.MaxTraversalDepth {
		t.Fatalf("unexpected log: %+v", event)
	}
}
