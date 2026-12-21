package config

import (
	"errors"
	"os"
	"strings"
)

type Config struct {
	HTTPAddr     string
	DatabaseURL  string
	ServiceToken string
}

func Load() (Config, error) {
	cfg := Config{
		HTTPAddr:     os.Getenv("HTTP_ADDR"),
		DatabaseURL:  os.Getenv("REBAC_DATABASE_URL"),
		ServiceToken: os.Getenv("SERVICE_TOKEN"),
	}

	if cfg.HTTPAddr == "" {
		cfg.HTTPAddr = ":8081"
	}

	if strings.TrimSpace(cfg.DatabaseURL) == "" {
		return Config{}, errors.New("REBAC_DATABASE_URL is required")
	}

	if strings.TrimSpace(cfg.ServiceToken) == "" {
		return Config{}, errors.New("SERVICE_TOKEN is required")
	}

	return cfg, nil
}
