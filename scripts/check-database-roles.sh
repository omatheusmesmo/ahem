#!/usr/bin/env bash
# Runs PostgreSQL and the database-role service of deploy/compose.yaml, without the server, and checks the
# runtime role on a new database, on an upgraded one and with a secrets override that does not mount the files
# into database-role. Requires Docker.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

project="ahem-roles-$$"
POSTGRES_PASSWORD="$(openssl rand -hex 16)"
AHEM_SESSION_ENCRYPTION_KEY="$(openssl rand -base64 32)"
AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(openssl rand -base64 32)"
runtime_password="$(openssl rand -hex 16)"
export POSTGRES_PASSWORD AHEM_SESSION_ENCRYPTION_KEY AHEM_PUBLIC_MEDIA_SIGNING_KEY

compose() {
    docker compose --env-file /dev/null -p "$project" -f deploy/compose.yaml "$@"
}

cleanup() {
    compose down --volumes --remove-orphans >/dev/null 2>&1 || true
}
trap cleanup EXIT

fail() {
    printf 'FAILED: %s\n' "$1" >&2
    exit 1
}

ensure_role() {
    compose run --rm -T --no-deps database-role 2>&1
}

owner_sql() {
    compose exec -T postgres psql -v ON_ERROR_STOP=1 -U ahem -d ahem -Atc "$1"
}

runtime_sql() {
    compose exec -T -e "PGPASSWORD=$runtime_password" postgres \
        psql -v ON_ERROR_STOP=1 -h 127.0.0.1 -U ahem_app -d ahem -Atc "$1" 2>&1
}

compose up -d --wait postgres

if output="$(ensure_role)"; then
    fail "a new database was accepted without a runtime role"
fi
grep -q 'AHEM_DB_RUNTIME_USER' <<<"$output" || fail "the refusal does not name the variable to set: $output"
printf 'ok: a new database needs a runtime role\n'

owner_sql 'create table flyway_schema_history (installed_rank integer);
    create table audit_event (id integer)' >/dev/null
ensure_role >/dev/null || fail "an existing single role installation does not start"
printf 'ok: an existing single role installation keeps starting\n'

export AHEM_DB_RUNTIME_USER=ahem_app AHEM_DB_RUNTIME_PASSWORD="$runtime_password"
for round in first second; do
    output="$(ensure_role)" || fail "$round run of database-role failed: $output"
    grep -qF "$runtime_password" <<<"$output" && fail "database-role printed the password"
    [ "$(runtime_sql 'select rolsuper or rolbypassrls from pg_roles where rolname = current_user')" = "f" ] ||
        fail "$round run: the runtime role bypasses row level security or cannot connect"
    runtime_sql 'select count(*) from audit_event' >/dev/null || fail "$round run: audit_event is not readable"
    for statement in 'delete from audit_event' 'select count(*) from flyway_schema_history' 'create table probe (id integer)'; do
        if runtime_sql "$statement" >/dev/null; then
            fail "$round run: the runtime role was allowed to run: $statement"
        fi
    done
    printf 'ok: %s run gives an existing database a least privilege runtime role\n' "$round"
done

if compose logs --no-color postgres | grep -qF "$runtime_password"; then
    fail "the PostgreSQL log holds the runtime password"
fi
printf 'ok: the PostgreSQL log does not hold the runtime password\n'

export AHEM_DB_RUNTIME_PASSWORD='' AHEM_DB_RUNTIME_PASSWORD_FILE=/run/secrets/not_mounted
output="$(ensure_role)" || fail "an unmounted secret file stops the stack: $output"
grep -q 'WARNING' <<<"$output" || fail "an unmounted secret file is not reported: $output"
printf 'ok: a secrets override without database-role keeps starting with a warning\n'
