#!/usr/bin/env bash
# Renders the base Compose file, alone and with the Cloudflare Tunnel overlay, and checks the merged result.
# Nothing is started and no image is pulled. This proves the network isolation and container limits of the
# stack, that the overlay publishes no host port and that the proxy trust is limited to the connector. It does
# not prove reachability at runtime.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

base=deploy/compose.yaml
overlay=deploy/compose.cloudflared.yaml
mcp_port=deploy/compose.mcp-port.yaml

export POSTGRES_PASSWORD="$(openssl rand -hex 16)"
export AHEM_SESSION_ENCRYPTION_KEY="$(openssl rand -base64 32)"
export AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(openssl rand -base64 32)"

render() {
    docker compose --env-file /dev/null "$@" config --format json
}

assert() {
    local description=$1
    local filter=$2
    if jq -e "$filter" <<<"$merged" >/dev/null; then
        printf 'ok: %s\n' "$description"
    else
        printf 'FAILED: %s\n' "$description" >&2
        exit 1
    fi
}

assert_isolation() {
    local label=$1
    assert "$label: postgres is only on the internal network" '(.services.postgres.networks | keys) == ["backend"] and .networks.backend.internal == true'
    assert "$label: postgres publishes no host port" '(.services.postgres.ports // []) | length == 0'
    assert "$label: only ahem, postgres and database-role join the internal network" '[.services | to_entries[] | select(.value.networks | has("backend")) | .key] | sort == ["ahem", "database-role", "postgres"]'
    assert "$label: database-role is only on the internal network, locked down like postgres" '.services["database-role"] | (.networks | keys) == ["backend"] and .user == "postgres" and .read_only == true and .cap_drop == ["ALL"] and ((.security_opt // []) | index("no-new-privileges:true") != null) and ((.ports // []) | length == 0)'
    assert "$label: database-role runs the postgres image" '.services["database-role"].image == .services.postgres.image'
    assert "$label: ahem starts only after the runtime role is ensured" '.services.ahem.depends_on["database-role"].condition == "service_completed_successfully"'
    assert "$label: ahem keeps a network with a way out" '(.services.ahem.networks | has("default")) and (.networks.default.internal != true)'
    assert "$label: the outbound network has the documented subnet" '.networks.default.ipam.config[0].subnet == "172.30.251.0/28"'
    assert "$label: ahem and postgres cannot gain privileges" '[.services.ahem, .services.postgres] | all((.security_opt // []) | index("no-new-privileges:true") != null)'
    assert "$label: ahem and postgres have a read-only root filesystem and no capabilities" '[.services.ahem, .services.postgres] | all(.read_only == true and .cap_drop == ["ALL"] and ((.cap_add // []) | length == 0))'
    assert "$label: postgres does not start as root" '.services.postgres.user == "postgres"'
    assert "$label: the postgres image is pinned by digest" '.services.postgres.image | test("@sha256:[0-9a-f]{64}$")'
    assert "$label: ahem and postgres have a process limit" '[.services.ahem, .services.postgres] | all((.pids_limit // 0 | tonumber) > 0)'
    assert "$label: no service mounts the Docker socket" '[.services[] | (.volumes // [])[] | .source // "" | select(test("docker[.]sock|podman[.]sock"))] | length == 0'
    assert "$label: the management interface stays on loopback and unpublished" '.services.ahem.environment.QUARKUS_MANAGEMENT_HOST == "127.0.0.1" and ([.services.ahem.ports // [] | .[] | select(.target == 9000)] | length == 0)'
}

merged="$(render -f "$base")"
assert_isolation base
assert "base: ahem is published on loopback port 8080 only" '[.services.ahem.ports[] | [.host_ip, (.published | tostring), .target]] == [["127.0.0.1", "8080", 8080]]'

assert "base: the MCP server is off without its profile" '.services | has("ahem-mcp") | not'
assert "base: one database role unless a runtime role is named" '.services.ahem.environment | .QUARKUS_DATASOURCE_USERNAME == "ahem" and .AHEM_DB_MIGRATION_USER == "" and .AHEM_DB_MIGRATION_PASSWORD == ""'

merged="$(AHEM_DB_RUNTIME_USER=ahem_app AHEM_DB_RUNTIME_PASSWORD=runtime-check render -f "$base")"
assert "two roles: the server connects as the runtime role" '.services.ahem.environment | .QUARKUS_DATASOURCE_USERNAME == "ahem_app" and .QUARKUS_DATASOURCE_PASSWORD == "runtime-check"'
assert "two roles: the migrations run as the owner" '.services.ahem.environment.AHEM_DB_MIGRATION_USER == "ahem" and (.services.ahem.environment.AHEM_DB_MIGRATION_PASSWORD | length > 0)'
assert "two roles: PostgreSQL gets the runtime role to create" '[.services.postgres, .services["database-role"]] | all(.environment.AHEM_DB_RUNTIME_USER == "ahem_app")'

merged="$(
    unset POSTGRES_PASSWORD AHEM_SESSION_ENCRYPTION_KEY AHEM_PUBLIC_MEDIA_SIGNING_KEY
    POSTGRES_PASSWORD_FILE=/run/secrets/db_owner_password \
        AHEM_SESSION_ENCRYPTION_KEY_FILE=/run/secrets/session_key \
        AHEM_PUBLIC_MEDIA_SIGNING_KEY_FILE=/run/secrets/media_key \
        render -f "$base"
)"
assert "secret files: the stack renders without any plain secret" '[.services.ahem.environment, .services.postgres.environment] | [.[] | .POSTGRES_PASSWORD, .QUARKUS_DATASOURCE_PASSWORD, .QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY, .AHEM_PUBLIC_MEDIA_SIGNING_KEY] | all(. == null or . == "")'
assert "secret files: the file variables reach the containers" '.services.ahem.environment.AHEM_SESSION_ENCRYPTION_KEY_FILE == "/run/secrets/session_key" and .services.ahem.environment.AHEM_PUBLIC_MEDIA_SIGNING_KEY_FILE == "/run/secrets/media_key" and .services.postgres.environment.POSTGRES_PASSWORD_FILE == "/run/secrets/db_owner_password"'

for required in POSTGRES_PASSWORD AHEM_SESSION_ENCRYPTION_KEY AHEM_PUBLIC_MEDIA_SIGNING_KEY; do
    if (unset "$required" && render -f "$base" >/dev/null 2>&1); then
        printf 'FAILED: the stack renders without %s or %s_FILE\n' "$required" "$required" >&2
        exit 1
    fi
    printf 'ok: %s or %s_FILE is required\n' "$required" "$required"
done

merged="$(render -f "$base" --profile mcp)"
assert_isolation "mcp profile"
assert "mcp profile: the MCP server publishes no host port" '(.services["ahem-mcp"].ports // []) | length == 0'
assert "mcp profile: the MCP server stays off the internal network" '(.services["ahem-mcp"].networks | keys) == ["default"]'
assert "mcp profile: the MCP server calls Ahem by its service name" '.services["ahem-mcp"].environment.AHEM_MCP_API_URL == "http://ahem:8080"'
assert "mcp profile: OAuth clients are told the default address of Ahem" '.services["ahem-mcp"].environment.AHEM_MCP_SERVER_URL == "http://localhost:8080"'
assert "mcp profile: approval through MCP is off" '.services["ahem-mcp"].environment.AHEM_MCP_ALLOW_APPROVAL == "false"'
assert "mcp profile: the MCP server is limited and cannot gain privileges" '.services["ahem-mcp"] | (.mem_limit | tonumber) == 134217728 and (.pids_limit | tonumber) > 0 and .read_only == true and ((.security_opt // []) | index("no-new-privileges:true") != null)'

merged="$(AHEM_PUBLIC_BASE_URL=https://ahem.example.com render -f "$base" --profile mcp)"
assert "mcp profile: OAuth clients are told the public address of Ahem" '.services["ahem-mcp"].environment | .AHEM_MCP_SERVER_URL == "https://ahem.example.com" and .AHEM_MCP_API_URL == "http://ahem:8080"'

merged="$(render -f "$base" -f "$mcp_port" --profile mcp)"
assert "mcp port: the MCP server is published on loopback port 8081 only" '[.services["ahem-mcp"].ports[] | [.host_ip, (.published | tostring), .target]] == [["127.0.0.1", "8081", 8081]]'

merged="$(render -f "$base" -f "$overlay")"
assert_isolation overlay

assert "ahem publishes no host port" '(.services.ahem.ports // []) | length == 0'
assert "cloudflared publishes no host port" '(.services.cloudflared.ports // []) | length == 0'
assert "no service in the merged file publishes a host port" '[.services[] | (.ports // [])] | add // [] | length == 0'
assert "ahem joins the edge network" '(.services.ahem.networks // {}) | has("edge")'
assert "cloudflared joins only the edge network" '(.services.cloudflared.networks | keys) == ["edge"]'
assert "postgres stays off the edge network" '(.services.postgres.networks // {}) | has("edge") | not'
assert "ahem trusts only the connector address" '.services.ahem.environment.QUARKUS_HTTP_PROXY_TRUSTED_PROXIES == .services.cloudflared.networks.edge.ipv4_address'
assert "ahem forwards proxy addresses" '.services.ahem.environment.QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING == "true"'
assert "connector image is pinned by digest" '.services.cloudflared.image | test("@sha256:[0-9a-f]{64}$")'
assert "cloudflared is limited and cannot gain privileges" '.services.cloudflared | .read_only == true and .cap_drop == ["ALL"] and ((.cap_add // []) | length == 0) and ((.security_opt // []) | index("no-new-privileges:true") != null) and ((.mem_limit // 0 | tonumber) > 0) and ((.pids_limit // 0 | tonumber) > 0)'
