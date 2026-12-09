package health

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"time"
)

type Pinger interface {
	PingContext(context.Context) error
}

type Handler struct {
	DB Pinger
}

type response struct {
	Service   string            `json:"service"`
	Status    string            `json:"status"`
	Checks    map[string]string `json:"checks,omitempty"`
	Timestamp time.Time         `json:"timestamp"`
}

func (h Handler) Live(w http.ResponseWriter, _ *http.Request) {
	write(w, http.StatusOK, "UP", nil)
}

func (h Handler) Ready(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
	defer cancel()
	status, code := "UP", http.StatusOK
	if err := h.DB.PingContext(ctx); err != nil {
		status, code = "DOWN", http.StatusServiceUnavailable
	}
	write(w, code, status, map[string]string{"postgresql": status})
}

func write(w http.ResponseWriter, code int, status string, checks map[string]string) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(code)
	if err := json.NewEncoder(w).Encode(response{"rebac-go", status, checks, time.Now().UTC()}); err != nil {
		slog.Warn("health response could not be written")
	}
}
