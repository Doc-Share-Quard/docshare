package httpserver

import (
	"net/http"
	"time"

	"docshare-guard/rebac-go/internal/health"
	"docshare-guard/rebac-go/internal/rebac"
)

func New(
	addr string,
	db health.Pinger,
	serviceToken string,
	repository *rebac.Repository,
	engine *rebac.Engine,
) *http.Server {
	healthHandler := health.Handler{DB: db}
	relationshipHandler := NewRelationshipHandler(repository)
	checkHandler := NewCheckHandler(engine)
	advancedHandler := NewAdvancedHandler(repository, engine)

	mux := http.NewServeMux()

	mux.HandleFunc("GET /health/live", healthHandler.Live)
	mux.HandleFunc("GET /health/ready", healthHandler.Ready)

	apiMux := http.NewServeMux()

	apiMux.HandleFunc("POST /v1/relationships", relationshipHandler.Add)
	apiMux.HandleFunc("DELETE /v1/relationships", relationshipHandler.Delete)

	apiMux.HandleFunc("POST /v1/check", checkHandler.Check)
	apiMux.HandleFunc("POST /v1/check/batch", advancedHandler.BatchCheck)

	apiMux.HandleFunc(
		"GET /v1/objects/{type}/{id}/effective-access",
		advancedHandler.EffectiveAccess,
	)

	apiMux.HandleFunc("GET /v1/schema", advancedHandler.Schema)

	mux.Handle("/v1/", serviceAuth(serviceToken, apiMux))

	return &http.Server{
		Addr:              addr,
		Handler:           mux,
		ReadHeaderTimeout: 3 * time.Second,
		ReadTimeout:       5 * time.Second,
		WriteTimeout:      5 * time.Second,
		IdleTimeout:       30 * time.Second,
	}
}
