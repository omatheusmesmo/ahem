#!/usr/bin/env bash
# Measures the footprint of the native build: executable sizes, container image size, startup time
# and resident memory after startup. Run it from the repository root after `./mvnw verify -Dnative`.
# The server needs its database, so it is started with deploy/compose.yaml under a throwaway
# project, which also proves that the stack reaches a healthy state.
# It prints a Markdown table, and appends it to the job summary when run on GitHub Actions.
set -euo pipefail

image="${1:-ahem:footprint}"
project="ahem-footprint-$$"
port="${AHEM_FOOTPRINT_PORT:-18080}"

server_bin=$(ls ahem-server/target/*-runner)
cli_bin=$(ls ahem-cli/target/*-runner)

docker build -q -f ahem-server/src/main/docker/Dockerfile.native-micro -t "$image" ahem-server > /dev/null

export AHEM_IMAGE="$image"
export AHEM_HTTP_PORT="$port"
export POSTGRES_PASSWORD="footprint-$(head -c 18 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9')"
export AHEM_SESSION_ENCRYPTION_KEY="$(head -c 32 /dev/urandom | base64)"
export AHEM_VAULT_KEYS_1="$(head -c 32 /dev/urandom | base64)"
export AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(head -c 32 /dev/urandom | base64)"
export AHEM_BOOTSTRAP_API_KEY="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=')"
compose=(docker compose -p "$project" -f deploy/compose.yaml)

cleanup() {
  "${compose[@]}" down -v > /dev/null 2>&1 || true
}
trap cleanup EXIT

if ! "${compose[@]}" up -d --no-build --wait --wait-timeout 120 > /dev/null 2>&1; then
  echo "The stack did not become healthy" >&2
  "${compose[@]}" ps >&2
  "${compose[@]}" logs --tail 80 >&2
  exit 1
fi

info=$(curl -fsS -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" "http://127.0.0.1:$port/api/v1/info")
ready=$(curl -fsS "http://127.0.0.1:$port/q/health/ready" | tr -d '\n')

sleep 2
container=$("${compose[@]}" ps -q ahem)
startup=$(docker logs "$container" 2>&1 | sed -n 's/.*started in \([0-9.]*s\).*/\1/p' | head -1)
pid=$(docker inspect -f '{{.State.Pid}}' "$container")
rss_kb=$(awk '/^VmRSS:/ {print $2}' "/proc/$pid/status" 2> /dev/null || true)
if [ -z "$rss_kb" ]; then
  rss_kb=$(sudo -n awk '/^VmRSS:/ {print $2}' "/proc/$pid/status")
fi

mib() {
  awk -v bytes="$1" 'BEGIN { printf "%.1f MiB", bytes / 1048576 }'
}

report=$(cat <<TABLE
### Native footprint ($(uname -m))

| Measure | Value |
| --- | --- |
| Server native executable | $(mib "$(stat -c %s "$server_bin")") |
| CLI native executable | $(mib "$(stat -c %s "$cli_bin")") |
| Server container image | $(mib "$(docker image inspect -f '{{.Size}}' "$image")") |
| Startup time, migrations included (Quarkus log) | ${startup:-unknown} |
| Resident memory after startup | $(mib "$((rss_kb * 1024))") |

\`GET /api/v1/info\` answered: \`$info\`

\`GET /q/health/ready\` answered: \`$ready\`
TABLE
)

echo "$report"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  echo "$report" >> "$GITHUB_STEP_SUMMARY"
fi
