#!/usr/bin/env bash
# Starts Ahem and PostgreSQL through the Cloudflare Tunnel overlay, without the connector, and checks that the
# host cannot reach them and that PostgreSQL has no way out. Requires Docker, AHEM_IMAGE (the server image to run) and ALPINE_IMAGE (a small image
# with busybox wget for the positive control), both pinned by digest by the caller. The connector is never
# started because it has no credentials here.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

base=deploy/compose.yaml
overlay=deploy/compose.cloudflared.yaml
server_port=8080
database_port=5432
healthy_timeout=180
probe_image="${ALPINE_IMAGE:?ALPINE_IMAGE must name a pinned image}"
: "${AHEM_IMAGE:?AHEM_IMAGE must name the server image}"

compose() {
    docker compose -f "$base" -f "$overlay" "$@"
}

cleanup() {
    compose down --volumes --remove-orphans >/dev/null 2>&1 || true
}
trap cleanup EXIT

POSTGRES_PASSWORD="$(openssl rand -hex 16)"
AHEM_SESSION_ENCRYPTION_KEY="$(openssl rand -base64 32)"
AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(openssl rand -base64 32)"
AHEM_VAULT_KEYS_1="$(openssl rand -base64 32)"
AHEM_PUBLIC_BASE_URL=https://ahem.example.com
AHEM_DB_RUNTIME_USER=ahem_app
AHEM_DB_RUNTIME_PASSWORD="$(openssl rand -hex 16)"
export AHEM_DB_RUNTIME_USER AHEM_DB_RUNTIME_PASSWORD
export POSTGRES_PASSWORD AHEM_SESSION_ENCRYPTION_KEY AHEM_PUBLIC_MEDIA_SIGNING_KEY AHEM_VAULT_KEYS_1 AHEM_PUBLIC_BASE_URL

compose up -d postgres ahem

ahem_id="$(compose ps -a -q ahem)"
if [ -z "$ahem_id" ]; then
    echo "FAILED: the ahem container was not created" >&2
    exit 1
fi

wait_for_healthy() {
    local deadline=$((SECONDS + healthy_timeout))
    local health state
    while true; do
        health="$(docker inspect --format '{{.State.Health.Status}}' "$ahem_id")"
        state="$(docker inspect --format '{{.State.Status}}' "$ahem_id")"
        if [ "$health" = "healthy" ]; then
            printf 'ok: ahem reports healthy through its own health check\n'
            return 0
        fi
        if [ "$state" != "running" ] || [ "$health" = "unhealthy" ] || [ "$SECONDS" -ge "$deadline" ]; then
            printf 'FAILED: ahem is not healthy (state=%s, health=%s)\n' "$state" "$health" >&2
            compose logs --no-color ahem postgres >&2 || true
            return 1
        fi
        sleep 3
    done
}

wait_for_healthy

database_sql() {
    compose exec -T postgres psql -v ON_ERROR_STOP=1 -U ahem -d ahem -Atc "$1"
}

# Every client connection over the network is the server's: psql above uses the local socket.
connected="$(database_sql "select string_agg(distinct r.rolname || ' ' || r.rolsuper || ' ' || r.rolbypassrls, ',')
    from pg_stat_activity a join pg_roles r on r.oid = a.usesysid
    where a.datname = current_database() and a.client_addr is not null")"
if [ "$connected" != "ahem_app false false" ]; then
    printf 'FAILED: the server must connect as ahem_app, neither superuser nor BYPASSRLS, got: %s\n' "$connected" >&2
    exit 1
fi
owned="$(database_sql "select count(*) from pg_class where relowner = 'ahem_app'::regrole")"
if [ "$owned" != "0" ]; then
    printf 'FAILED: the runtime role owns %s relations\n' "$owned" >&2
    exit 1
fi
printf 'ok: the server connects as a runtime role that row level security applies to\n'

docker pull -q "$probe_image" >/dev/null

postgres_id="$(compose ps -a -q postgres)"

# The server image has no shell, so the connection is opened by a second container that shares the network
# namespace of the one under test.
opens_connection() {
    timeout 30 docker run --rm --network "container:$1" --entrypoint nc "$probe_image" -z -w 10 1.1.1.1 443 >/dev/null 2>&1
}

if ! opens_connection "$ahem_id"; then
    echo "FAILED: ahem cannot open an outbound connection, so the PostgreSQL check would prove nothing" >&2
    exit 1
fi
printf 'ok: ahem opens an outbound connection\n'
if opens_connection "$postgres_id"; then
    echo "FAILED: postgres opened an outbound connection" >&2
    exit 1
fi
routes="$(docker exec "$postgres_id" cat /proc/net/route)"
if awk 'NR > 1 && $2 == "00000000" { found = 1 } END { exit !found }' <<<"$routes"; then
    printf 'FAILED: postgres has a default route\n%s\n' "$routes" >&2
    exit 1
fi
printf 'ok: postgres has no default route and cannot open an outbound connection\n'

docker network inspect ahem_edge >/dev/null

probe_output="$(docker run --rm --network ahem_edge --entrypoint wget "$probe_image" -S -O /dev/null "http://ahem:${server_port}/q/health/live" 2>&1 || true)"
if ! grep -q 'HTTP/1\.' <<<"$probe_output"; then
    printf 'FAILED: no HTTP answer from ahem:%s on the edge network\n%s\n' "$server_port" "$probe_output" >&2
    compose logs --no-color ahem >&2 || true
    exit 1
fi
printf 'ok: a container on the edge network gets an HTTP answer from ahem\n'

for service in ahem postgres; do
    id="$(compose ps -a -q "$service")"
    docker inspect "$id" | jq -e '.[0].HostConfig.PortBindings | length == 0' >/dev/null
    docker inspect "$id" | jq -e '[.[0].NetworkSettings.Ports[]? | select(. != null)] | length == 0' >/dev/null
    printf 'ok: %s has no port binding in docker inspect\n' "$service"
done

assert_refused() {
    local address=$1
    local port=$2
    local rc=0
    curl -sS --max-time 5 -o /dev/null "http://${address}:${port}/" || rc=$?
    if [ "$rc" -ne 7 ]; then
        printf 'FAILED: %s:%s was not refused (curl exit %s, expected 7 for connection refused)\n' "$address" "$port" "$rc" >&2
        exit 1
    fi
    printf 'ok: %s:%s is refused from the runner\n' "$address" "$port"
}

runner_address="$(hostname -I | awk '{print $1}')"
if [ -z "$runner_address" ]; then
    echo "FAILED: the runner has no non-loopback address to test" >&2
    exit 1
fi

for address in 127.0.0.1 "$runner_address"; do
    assert_refused "$address" "$server_port"
    assert_refused "$address" "$database_port"
done
