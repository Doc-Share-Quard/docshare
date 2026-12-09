package health

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

type pingFunc func(context.Context) error

func (f pingFunc) PingContext(ctx context.Context) error { return f(ctx) }

func TestLive(t *testing.T) {
	w := httptest.NewRecorder()
	Handler{}.Live(w, httptest.NewRequest(http.MethodGet, "/health/live", nil))
	var body response
	if err := json.Unmarshal(w.Body.Bytes(), &body); err != nil {
		t.Fatal(err)
	}
	if w.Code != 200 || body.Service != "rebac-go" || body.Status != "UP" || body.Checks != nil || body.Timestamp.IsZero() {
		t.Fatalf("unexpected liveness: %d %s", w.Code, w.Body)
	}
}

func TestReady(t *testing.T) {
	tests := []struct {
		name string
		err  error
		code int
		want string
	}{
		{"available", nil, 200, "UP"},
		{"unavailable", errors.New("private connection details"), 503, "DOWN"},
		{"timeout", context.DeadlineExceeded, 503, "DOWN"},
	}
	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			h := Handler{DB: pingFunc(func(ctx context.Context) error {
				deadline, ok := ctx.Deadline()
				if !ok || time.Until(deadline) > 2*time.Second {
					t.Fatal("expected a two-second deadline")
				}
				return test.err
			})}
			w := httptest.NewRecorder()
			h.Ready(w, httptest.NewRequest(http.MethodGet, "/health/ready", nil))
			var body response
			if err := json.Unmarshal(w.Body.Bytes(), &body); err != nil {
				t.Fatal(err)
			}
			if w.Code != test.code || body.Status != test.want || body.Checks["postgresql"] != test.want ||
				strings.Contains(w.Body.String(), "private connection details") {
				t.Fatalf("unexpected readiness: %d %s", w.Code, w.Body)
			}
		})
	}
}
