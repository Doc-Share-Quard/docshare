#!/bin/sh
set -eu

: "${POSTGRES_USER:?POSTGRES_USER is required}"
: "${POSTGRES_DB:?POSTGRES_DB is required}"
: "${APP_DB_PASSWORD:?APP_DB_PASSWORD is required}"
: "${REBAC_DB_PASSWORD:?REBAC_DB_PASSWORD is required}"

psql --set=ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" \
  --dbname "$POSTGRES_DB" \
  --set=app_password="$APP_DB_PASSWORD" \
  --set=rebac_password="$REBAC_DB_PASSWORD" <<'SQL'
CREATE ROLE docshare_app LOGIN PASSWORD :'app_password';
CREATE ROLE docshare_rebac LOGIN PASSWORD :'rebac_password';
SQL
