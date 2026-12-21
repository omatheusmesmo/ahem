#!/usr/bin/env bash
# Renders the Cloudflare Tunnel overlay with Docker Compose and checks the merged result. Nothing is started and
# no image is pulled. This proves that Ahem and the connector publish no host port and that the proxy trust is
# limited to the connector. It does not prove reachability at runtime.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

base=deploy/compose.yaml
overlay=deploy/compose.cloudflared.yaml

export POSTGRES_PASSWORD="$(openssl rand -hex 16)"
export AHEM_SESSION_ENCRYPTION_KEY="$(openssl rand -base64 32)"
export AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(openssl rand -base64 32)"

merged="$(docker compose -f "$base" -f "$overlay" config --format json)"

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

assert "ahem publishes no host port" '(.services.ahem.ports // []) | length == 0'
assert "cloudflared publishes no host port" '(.services.cloudflared.ports // []) | length == 0'
assert "no service in the merged file publishes a host port" '[.services[] | (.ports // [])] | add // [] | length == 0'
assert "ahem joins the edge network" '(.services.ahem.networks // {}) | has("edge")'
assert "cloudflared joins only the edge network" '(.services.cloudflared.networks | keys) == ["edge"]'
assert "postgres stays off the edge network" '(.services.postgres.networks // {}) | has("edge") | not'
assert "ahem trusts only the connector address" '.services.ahem.environment.QUARKUS_HTTP_PROXY_TRUSTED_PROXIES == .services.cloudflared.networks.edge.ipv4_address'
assert "ahem forwards proxy addresses" '.services.ahem.environment.QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING == "true"'
assert "connector image is pinned by digest" '.services.cloudflared.image | test("@sha256:[0-9a-f]{64}$")'
