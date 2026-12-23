#!/usr/bin/env bash
# Creates the role the server connects with, so that row level security applies to it. It runs twice over:
# PostgreSQL runs it once on an empty data directory, and the database-role service of the Compose file runs it
# with --ensure before every start of the server, which is how an existing volume gets the role and how a new
# password takes effect. It is safe to run again.
# Without AHEM_DB_RUNTIME_USER the stack keeps the single role POSTGRES_USER, which --ensure accepts only for a
# database that Ahem already uses.
# --ensure does nothing when a password file is not mounted in its container: an installation with its own
# secrets override keeps working until the override lists the files for database-role too.
set -euo pipefail

ensure=false
if [ "${1:-}" = "--ensure" ]; then
    ensure=true
fi
owner="${POSTGRES_USER:-postgres}"
database="${POSTGRES_DB:-$owner}"

unreadable() {
    echo "WARNING: cannot read the file named by $1, so the runtime role was left as it is." \
        "Mount the secret into the database-role service too: see the database roles page of the documentation." >&2
    exit 0
}

if [ "$ensure" = true ]; then
    export PGHOST="${PGHOST:-postgres}"
    if [ -n "${POSTGRES_PASSWORD_FILE:-}" ]; then
        [ -r "$POSTGRES_PASSWORD_FILE" ] || unreadable POSTGRES_PASSWORD_FILE
        PGPASSWORD="$(cat "$POSTGRES_PASSWORD_FILE")"
    else
        PGPASSWORD="${POSTGRES_PASSWORD:-}"
    fi
    export PGPASSWORD
fi

if [ -z "${AHEM_DB_RUNTIME_USER:-}" ]; then
    if [ -n "${AHEM_DB_RUNTIME_PASSWORD:-}${AHEM_DB_RUNTIME_PASSWORD_FILE:-}" ]; then
        echo "A runtime password is set without AHEM_DB_RUNTIME_USER. Set AHEM_DB_RUNTIME_USER=ahem_app" >&2
        exit 1
    fi
    if [ "$ensure" = true ]; then
        history="$(psql -v ON_ERROR_STOP=1 --username "$owner" --dbname "$database" --tuples-only --no-align \
            --command "SELECT to_regclass('public.flyway_schema_history') IS NOT NULL")"
        if [ "$history" != "t" ]; then
            echo "A new installation needs a runtime database role: set AHEM_DB_RUNTIME_USER=ahem_app and" \
                "AHEM_DB_RUNTIME_PASSWORD (openssl rand -base64 32) in deploy/.env, then start the stack again." >&2
            exit 1
        fi
        echo "WARNING: the server connects as the database owner, so row level security is not in effect." \
            "Set AHEM_DB_RUNTIME_USER and AHEM_DB_RUNTIME_PASSWORD in deploy/.env and start the stack again." >&2
    else
        echo "AHEM_DB_RUNTIME_USER is not set: no runtime role to create"
    fi
    exit 0
fi
if [ -n "${AHEM_DB_RUNTIME_PASSWORD_FILE:-}" ]; then
    if [ "$ensure" = true ] && [ ! -r "$AHEM_DB_RUNTIME_PASSWORD_FILE" ]; then
        unreadable AHEM_DB_RUNTIME_PASSWORD_FILE
    fi
    AHEM_DB_RUNTIME_PASSWORD="$(cat "$AHEM_DB_RUNTIME_PASSWORD_FILE")"
fi
if [ -z "${AHEM_DB_RUNTIME_PASSWORD:-}" ]; then
    echo "Set AHEM_DB_RUNTIME_PASSWORD or AHEM_DB_RUNTIME_PASSWORD_FILE" >&2
    exit 1
fi
if [ "$AHEM_DB_RUNTIME_USER" = "$owner" ]; then
    echo "AHEM_DB_RUNTIME_USER must differ from POSTGRES_USER, which owns the schema" >&2
    exit 1
fi
export AHEM_DB_RUNTIME_PASSWORD

psql -v ON_ERROR_STOP=1 --single-transaction --username "$owner" --dbname "$database" --file=- <<'SQL'
\set VERBOSITY terse
\set SHOW_CONTEXT never
\getenv runtime_user AHEM_DB_RUNTIME_USER
\getenv runtime_password AHEM_DB_RUNTIME_PASSWORD

/* Keeps the statement that carries the password out of the PostgreSQL log, also when it fails. */
SELECT set_config('log_statement', 'none', true),
       set_config('log_min_error_statement', 'panic', true),
       set_config('log_min_duration_statement', '-1', true)
WHERE (SELECT rolsuper FROM pg_roles WHERE rolname = current_user);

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
SELECT format('GRANT EXECUTE ON FUNCTION public.purge_audit_events(timestamptz, integer) TO %I', :'runtime_user')
WHERE to_regprocedure('public.purge_audit_events(timestamptz, integer)') IS NOT NULL \gexec
SQL
