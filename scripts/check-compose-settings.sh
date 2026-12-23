#!/usr/bin/env bash
# Proves that every variable of deploy/.env.example reaches the container that reads it, by rendering the
# Compose files with a marker value for each one. A key that is added to the example file and to no Compose
# file fails here. It also proves that an unset setting is not passed to the server as an empty value and
# that the server does not receive the secrets of another container. Nothing is started.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

base=deploy/compose.yaml
overlay=deploy/compose.cloudflared.yaml
mcp_port=deploy/compose.mcp-port.yaml

probes="$(mktemp)"
required="$(mktemp)"
trap 'rm -f "$probes" "$required"' EXIT

mapfile -t keys < <(sed -nE 's/^(# )?([A-Z][A-Z0-9_]+)=.*/\2/p' deploy/.env.example | sort -u)
if ((${#keys[@]} == 0)); then
    echo 'FAILED: no keys found in deploy/.env.example' >&2
    exit 1
fi

value_of() {
    case $1 in
        AHEM_HTTP_BIND) echo 127.0.0.9 ;;
        AHEM_HTTP_PORT) echo 18080 ;;
        AHEM_MCP_PORT) echo 18081 ;;
        AHEM_EGRESS_SUBNET) echo 10.201.0.0/28 ;;
        AHEM_EDGE_SUBNET) echo 10.202.0.0/29 ;;
        AHEM_CLOUDFLARED_IP) echo 10.202.0.2 ;;
        *) echo "probe-$1" ;;
    esac
}

# Where a key has to arrive, as a jq test of the rendered stack. Most keys keep their name in the server.
expectation() {
    case $1 in
        POSTGRES_DB | POSTGRES_USER | POSTGRES_PASSWORD | POSTGRES_PASSWORD_FILE) echo ".services.postgres.environment.$1 == \$v" ;;
        AHEM_DB_RUNTIME_USER) echo '.services.ahem.environment.QUARKUS_DATASOURCE_USERNAME == $v' ;;
        AHEM_DB_RUNTIME_PASSWORD) echo '.services.ahem.environment.QUARKUS_DATASOURCE_PASSWORD == $v' ;;
        AHEM_DB_RUNTIME_PASSWORD_FILE) echo '.services.ahem.environment.QUARKUS_DATASOURCE_PASSWORD_FILE == $v' ;;
        AHEM_SESSION_ENCRYPTION_KEY) echo '.services.ahem.environment.QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY == $v' ;;
        AHEM_IMAGE) echo '.services.ahem.image == $v' ;;
        AHEM_MAX_HEAP) echo '.services.ahem.command == ["-Xmx" + $v]' ;;
        AHEM_HTTP_BIND) echo '.services.ahem.ports[0].host_ip == $v' ;;
        AHEM_HTTP_PORT) echo '(.services.ahem.ports[0].published | tostring) == $v' ;;
        AHEM_EGRESS_SUBNET) echo '.networks.default.ipam.config[0].subnet == $v' ;;
        AHEM_MCP_IMAGE) echo '.services["ahem-mcp"].image == $v' ;;
        AHEM_MCP_MAX_HEAP) echo '.services["ahem-mcp"].command == ["-Xmx" + $v]' ;;
        AHEM_MCP_PORT) echo '(.services["ahem-mcp"].ports[0].published | tostring) == $v' ;;
        AHEM_TRACING_*) echo "[.services.ahem, .services[\"ahem-mcp\"]] | all(.environment.$1 == \$v)" ;;
        AHEM_MCP_ALLOW_APPROVAL | AHEM_MCP_PUBLIC_BASE_URL) echo ".services[\"ahem-mcp\"].environment.$1 == \$v" ;;
        *) echo ".services.ahem.environment.$1 == \$v" ;;
    esac
}

# Keys that belong to no container of the stack: the CLI and a binary ahem-mcp run outside Compose read them.
# In the stack ahem-mcp calls the server directly, on the port and address that the Compose file fixes, and
# announces AHEM_PUBLIC_BASE_URL to OAuth clients.
outside_compose() {
    case $1 in
        AHEM_PROXY_* | AHEM_MCP_HTTP_PORT | AHEM_MCP_SERVER_URL | AHEM_MCP_API_URL) return 0 ;;
        *) return 1 ;;
    esac
}

render() {
    local env_file=$1
    shift
    env -i PATH="$PATH" HOME="$HOME" docker compose --env-file "$env_file" "$@" config --format json
}

for key in "${keys[@]}"; do
    printf '%s=%s\n' "$key" "$(value_of "$key")"
done >"$probes"
printf '%s=probe\n' POSTGRES_PASSWORD AHEM_SESSION_ENCRYPTION_KEY AHEM_PUBLIC_MEDIA_SIGNING_KEY >"$required"

stack="$(render "$probes" -f "$base" -f "$mcp_port" --profile mcp)"
tunnel="$(render "$probes" -f "$base" -f "$overlay")"

failures=0
fail() {
    printf 'FAILED: %s\n' "$1" >&2
    failures=$((failures + 1))
}

checked=0
for key in "${keys[@]}"; do
    outside_compose "$key" && continue
    case $key in
        AHEM_EDGE_SUBNET) merged=$tunnel filter='.networks.edge.ipam.config[0].subnet == $v' ;;
        AHEM_CLOUDFLARED_IP) merged=$tunnel filter='.services.cloudflared.networks.edge.ipv4_address == $v' ;;
        *) merged=$stack filter="$(expectation "$key")" ;;
    esac
    jq -e --arg v "$(value_of "$key")" "$filter" <<<"$merged" >/dev/null ||
        fail "$key set in deploy/.env does not reach its container ($filter)"
    checked=$((checked + 1))
done

# An unset setting must stay out of the environment, because the server refuses to start on an empty value of
# a typed setting. These four are built from other variables: an empty value means there is no password file
# and only one database role.
empty_allowed='["AHEM_DB_MIGRATION_PASSWORD", "AHEM_DB_MIGRATION_PASSWORD_FILE", "AHEM_DB_MIGRATION_USER",
  "QUARKUS_DATASOURCE_PASSWORD_FILE"]'
unset_mcp="$(render "$required" -f "$base" --profile mcp)"
while read -r name; do
    fail "$name is passed as an empty value while it is unset"
done < <(jq -r --argjson allowed "$empty_allowed" \
    '(.services.ahem.environment, .services["ahem-mcp"].environment) | to_entries[] | select(.value == "") | .key
    | select(. as $k | $allowed | index($k) | not)' <<<"$unset_mcp")

# Settings of Compose itself and of the MCP server are no business of the server.
foreign="$(jq -r '.services.ahem.environment | keys[]
    | select(test("^AHEM_(EDGE_SUBNET|EGRESS_SUBNET|CLOUDFLARED_IP|IMAGE|MAX_HEAP|HTTP_BIND|HTTP_PORT|MCP_)"))' <<<"$stack")"
[[ -z $foreign ]] || fail "the server receives settings of others: ${foreign//$'\n'/ }"

# The owner of the database is a secret of PostgreSQL. With two roles the server gets its password only to run
# the migrations.
leaked="$(jq -r '.services.ahem.environment | to_entries[]
    | select(.key | startswith("POSTGRES_")) | .key' <<<"$stack")"
[[ -z $leaked ]] || fail "the server receives $leaked"
holders="$(jq -r '.services.ahem.environment | to_entries[] | select(.value == "probe-POSTGRES_PASSWORD") | .key' <<<"$stack")"
[[ $holders == AHEM_DB_MIGRATION_PASSWORD ]] || fail "the database owner password is in: ${holders:-nothing}"
jq -e '.services["ahem-mcp"].environment | keys | map(select(startswith("AHEM_TRACING_") | not)) == ["AHEM_MCP_ALLOW_APPROVAL", "AHEM_MCP_API_URL", "AHEM_MCP_PUBLIC_BASE_URL", "AHEM_MCP_SERVER_URL"]' \
    <<<"$stack" >/dev/null || fail 'the MCP server receives more than its own four settings and those of tracing'

if ((failures > 0)); then
    printf '%d check(s) failed\n' "$failures" >&2
    exit 1
fi
printf 'ok: %d of %d keys of deploy/.env.example reach their container; the rest are read outside Compose\n' \
    "$checked" "${#keys[@]}"
