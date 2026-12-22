#!/usr/bin/env bash
# Smoke test of a running ahem-mcp: readiness, a refused anonymous request and an MCP initialize request.
# The key is made up: initialize is answered by the MCP server itself and no Ahem server is needed.
#
#   scripts/smoke-mcp.sh http://127.0.0.1:8081 [expected-version]
set -euo pipefail

base_url="${1:?Usage: smoke-mcp.sh <base-url> [expected-version]}"
expected_version="${2:-}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

ready=0
for _ in $(seq 1 60); do
  if curl -fsS --max-time 2 -o "$work/ready.json" "${base_url}/q/health/ready" 2>/dev/null; then
    ready=1
    break
  fi
  sleep 0.5
done
if [ "$ready" != "1" ]; then
  echo "smoke-mcp: ${base_url}/q/health/ready never answered" >&2
  exit 1
fi

initialize='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"ahem-smoke","version":"1.0"}}}'
post=(curl -sS --max-time 10 -X POST -H "Content-Type: application/json"
  -H "Accept: application/json, text/event-stream" -d "$initialize")

anonymous=$("${post[@]}" -o /dev/null -w '%{http_code}' "${base_url}/mcp")
if [ "$anonymous" != "401" ]; then
  echo "smoke-mcp: initialize without a key answered ${anonymous} instead of 401" >&2
  exit 1
fi

key="ahm_$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
status=$("${post[@]}" -H "Authorization: Bearer ${key}" -o "$work/initialize.out" -w '%{http_code}' "${base_url}/mcp")
if [ "$status" != "200" ]; then
  echo "smoke-mcp: initialize answered ${status} instead of 200" >&2
  cat "$work/initialize.out" >&2
  exit 1
fi

python3 -I - "$work/initialize.out" "$expected_version" <<'PYEOF'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as handle:
    body = handle.read().strip()
if not body.startswith("{"):
    body = next(line[5:] for line in body.splitlines() if line.startswith("data:"))
server = json.loads(body)["result"]["serverInfo"]
assert server["name"] == "ahem", server
if sys.argv[2]:
    assert server["version"] == sys.argv[2], server
print("smoke-mcp: ready, anonymous refused, initialize answered by", server["name"], server["version"])
PYEOF
