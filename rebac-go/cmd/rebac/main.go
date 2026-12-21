package main

import (
	"context"
	"docshare-guard/rebac-go/internal/config"
	"docshare-guard/rebac-go/internal/database"
	"docshare-guard/rebac-go/internal/httpserver"
	"docshare-guard/rebac-go/internal/rebac"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"
)

func main() {
	slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, nil)).With("service", "rebac-go"))
	if err := run(); err != nil {
		slog.Error(err.Error())
		os.Exit(1)
	}
}

func run() error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	cfg, err := config.Load()
	if err != nil {
		return err
	}
	db, err := database.Open(cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer db.Close()

	repository := rebac.NewRepository(db)
	engine := rebac.NewEngine(repository)

	server := httpserver.New(
		cfg.HTTPAddr,
		db,
		cfg.ServiceToken,
		repository,
		engine,
	)
	serverErrors := make(chan error, 1)
	go func() {
		serverErrors <- server.ListenAndServe()
	}()
	slog.Info("HTTP server starting")

	select {
	case err := <-serverErrors:
		if !errors.Is(err, http.ErrServerClosed) {
			return errors.New("HTTP server failed to listen")
		}
		return nil
	case <-ctx.Done():
		shutdown, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		slog.Info("HTTP server shutting down")
		return server.Shutdown(shutdown)
	}
}
