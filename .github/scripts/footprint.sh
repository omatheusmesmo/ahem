#!/usr/bin/env bash
# Measures the footprint of the native build: executable sizes, container image size, startup time
# and resident memory after startup. Run it from the repository root after `./mvnw verify -Dnative`.
# It prints a Markdown table, and appends it to the job summary when run on GitHub Actions.
set -euo pipefail

image="${1:-ahem:footprint}"
name="ahem-footprint-$$"

server_bin=$(ls ahem-server/target/*-runner)
cli_bin=$(ls ahem-cli/target/*-runner)

docker build -q -f ahem-server/src/main/docker/Dockerfile.native-micro -t "$image" ahem-server > /dev/null

cleanup() {
  docker rm -f "$name" > /dev/null 2>&1 || true
}
trap cleanup EXIT

docker run -d --name "$name" -p 127.0.0.1::8080 "$image" > /dev/null
port=$(docker port "$name" 8080/tcp | head -1 | sed 's/.*://')

health=starting
for _ in $(seq 1 60); do
  health=$(docker inspect -f '{{.State.Health.Status}}' "$name")
  [ "$health" = "healthy" ] && break
  sleep 0.5
done
if [ "$health" != "healthy" ]; then
  echo "The container did not become healthy (status: $health)" >&2
  docker logs "$name" >&2
  exit 1
fi

info=$(curl -fsS "http://127.0.0.1:$port/api/v1/info")

sleep 2
startup=$(docker logs "$name" 2>&1 | sed -n 's/.*started in \([0-9.]*s\).*/\1/p' | head -1)
pid=$(docker inspect -f '{{.State.Pid}}' "$name")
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
| Startup time (Quarkus log) | ${startup:-unknown} |
| Resident memory after startup | $(mib "$((rss_kb * 1024))") |

\`GET /api/v1/info\` answered: \`$info\`
TABLE
)

echo "$report"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  echo "$report" >> "$GITHUB_STEP_SUMMARY"
fi
