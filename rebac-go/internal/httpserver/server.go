package httpserver

import (
	"net/http"
	"time"

	"docshare-guard/rebac-go/internal/health"
)

func New(addr string, db health.Pinger) *http.Server {
	handler := health.Handler{DB: db}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health/live", handler.Live)
	mux.HandleFunc("GET /health/ready", handler.Ready)
	return &http.Server{
		Addr: addr, Handler: mux,
		ReadHeaderTimeout: 3 * time.Second,
		ReadTimeout:       5 * time.Second,
		WriteTimeout:      5 * time.Second,
		IdleTimeout:       30 * time.Second,
	}
}
