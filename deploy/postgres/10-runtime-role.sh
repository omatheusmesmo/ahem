#!/usr/bin/env bash
# Creates the role the server connects with when the stack runs with two roles. PostgreSQL runs it once, on an
# empty data directory. It is safe to run again, which is how an existing installation moves to two roles:
#   docker compose -f deploy/compose.yaml exec postgres bash /docker-entrypoint-initdb.d/10-runtime-role.sh
# Without AHEM_DB_RUNTIME_USER it does nothing, and the stack keeps the single role POSTGRES_USER.
set -euo pipefail

if [ -z "${AHEM_DB_RUNTIME_USER:-}" ]; then
    echo "AHEM_DB_RUNTIME_USER is not set: keeping a single database role"
    exit 0
fi
if [ -n "${AHEM_DB_RUNTIME_PASSWORD_FILE:-}" ]; then
    AHEM_DB_RUNTIME_PASSWORD="$(cat "$AHEM_DB_RUNTIME_PASSWORD_FILE")"
fi
if [ -z "${AHEM_DB_RUNTIME_PASSWORD:-}" ]; then
    echo "Set AHEM_DB_RUNTIME_PASSWORD or AHEM_DB_RUNTIME_PASSWORD_FILE" >&2
    exit 1
fi
owner="${POSTGRES_USER:-postgres}"
if [ "$AHEM_DB_RUNTIME_USER" = "$owner" ]; then
    echo "AHEM_DB_RUNTIME_USER must differ from POSTGRES_USER, which owns the schema" >&2
    exit 1
fi
export AHEM_DB_RUNTIME_PASSWORD

psql -v ON_ERROR_STOP=1 --username "$owner" --dbname "${POSTGRES_DB:-$owner}" <<'SQL'
\getenv runtime_user AHEM_DB_RUNTIME_USER
\getenv runtime_password AHEM_DB_RUNTIME_PASSWORD

SELECT format('CREATE ROLE %I', :'runtime_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'runtime_user') \gexec
ALTER ROLE :"runtime_user" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    PASSWORD :'runtime_password';

REVOKE TEMPORARY ON DATABASE :"DBNAME" FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT CONNECT ON DATABASE :"DBNAME" TO :"runtime_user";
GRANT USAGE ON SCHEMA public TO :"runtime_user";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO :"runtime_user";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO :"runtime_user";
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"runtime_user";
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO :"runtime_user";

SELECT format('REVOKE UPDATE, DELETE, TRUNCATE ON public.audit_event FROM %I', :'runtime_user')
WHERE to_regclass('public.audit_event') IS NOT NULL \gexec
SELECT format('REVOKE ALL ON public.flyway_schema_history FROM %I', :'runtime_user')
WHERE to_regclass('public.flyway_schema_history') IS NOT NULL \gexec
SQL
