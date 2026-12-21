\getenv app_password APP_DB_PASSWORD
\getenv rebac_password REBAC_DB_PASSWORD

CREATE ROLE docshare_app LOGIN PASSWORD :'app_password';
CREATE ROLE docshare_rebac LOGIN PASSWORD :'rebac_password';