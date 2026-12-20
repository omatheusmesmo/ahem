#!/usr/bin/env bash
# Measures the footprint of the build per module: ahem-server (native binary, container image,
# startup time, first request latency, RSS and build stats), ahem-cli (native binary, median
# `ahem version` runtime, peak RSS and build stats), ahem-mcp (native binary, startup time,
# first readiness latency, RSS and build stats) and shared library JAR sizes (ahem-api,
# ahem-kit). Run it from the repository root after `./mvnw verify -Dnative`.
# The server needs its database, so it is started with deploy/compose.yaml under a throwaway
# project, which also proves that the stack reaches a healthy state.
# It prints Markdown tables, and appends them to the job summary when run on GitHub Actions.
set -euo pipefail

image="${1:-ahem:footprint}"
project="ahem-footprint-$$"
port="${AHEM_FOOTPRINT_PORT:-18080}"
mcp_port="${AHEM_FOOTPRINT_MCP_PORT:-18081}"
server_budget_mib=512

format_bytes() {
  local bytes="${1:-}"
  if [ -z "$bytes" ] || ! [[ "$bytes" =~ ^[0-9]+$ ]]; then
    echo "n/a"
    return
  fi
  awk -v b="$bytes" 'BEGIN {
    if (b < 1048576) {
      printf "%.1f KiB", b / 1024
    } else {
      printf "%.1f MiB", b / 1048576
    }
  }'
}

format_duration_ms() {
  local ms="${1:-}"
  if [ -z "$ms" ] || ! [[ "$ms" =~ ^[0-9]+(\.[0-9]+)?$ ]]; then
    echo "unknown"
    return
  fi
  awk -v ms="$ms" 'BEGIN {
    if (ms < 1000) {
      printf "%.0f ms", ms
    } else {
      printf "%.2f s", ms / 1000
    }
  }'
}

seconds_to_duration() {
  local raw="${1:-}"
  local secs="${raw%s}"
  if [ -z "$secs" ] || ! [[ "$secs" =~ ^[0-9]+(\.[0-9]+)?$ ]]; then
    echo "unknown"
    return
  fi
  local ms
  ms=$(awk -v s="$secs" 'BEGIN { printf "%.3f", s * 1000 }')
  format_duration_ms "$ms"
}

read_build_stat() {
  local stats_file="$1"
  local field="$2"
  if [ -z "$stats_file" ] || [ ! -f "$stats_file" ]; then
    echo "n/a"
    return
  fi
  local value=""
  if command -v jq > /dev/null 2>&1; then
    value=$(jq -r ".image_details.${field}.bytes // empty" "$stats_file" 2> /dev/null || true)
  elif command -v python3 > /dev/null 2>&1; then
    value=$(python3 -c '
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as fh:
    data = json.load(fh)
node = data.get("image_details", {}).get(sys.argv[2], {})
val = node.get("bytes")
if isinstance(val, (int, float)):
    print(int(val))
' "$stats_file" "$field" 2> /dev/null || true)
  fi
  if [ -z "$value" ]; then
    echo "n/a"
    return
  fi
  format_bytes "$value"
}

find_stats_file() {
  local module="$1"
  local file=""
  for candidate in "$module"/target/*-native-image-source-jar/*-build-output-stats.json; do
    if [ -f "$candidate" ]; then
      file="$candidate"
      break
    fi
  done
  echo "$file"
}

find_module_jar() {
  local module="$1"
  local file=""
  for candidate in "$module"/target/"$module"-*.jar; do
    [ -f "$candidate" ] || continue
    case "$candidate" in
      *-sources.jar|*-tests.jar|*-javadoc.jar|*/original-*) continue ;;
    esac
    file="$candidate"
    break
  done
  echo "$file"
}

median_ms() {
  printf '%s\n' "$@" | sort -n | sed -n '2p'
}

if [ "${FOOTPRINT_LIB_ONLY:-0}" = "1" ]; then
  return 0 2> /dev/null || exit 0
fi

server_bin=$(ls ahem-server/target/*-runner)
cli_bin=$(ls ahem-cli/target/*-runner)
mcp_bin=$(ls ahem-mcp/target/*-runner)

server_stats=$(find_stats_file "ahem-server")
cli_stats=$(find_stats_file "ahem-cli")
mcp_stats=$(find_stats_file "ahem-mcp")

api_jar=$(find_module_jar "ahem-api")
kit_jar=$(find_module_jar "ahem-kit")
api_jar_size=$([ -n "$api_jar" ] && format_bytes "$(stat -c %s "$api_jar")" || echo "n/a")
kit_jar_size=$([ -n "$kit_jar" ] && format_bytes "$(stat -c %s "$kit_jar")" || echo "n/a")

docker build -q -f ahem-server/src/main/docker/Dockerfile.native-micro -t "$image" ahem-server > /dev/null

export AHEM_IMAGE="$image"
export AHEM_HTTP_PORT="$port"
export POSTGRES_PASSWORD="footprint-$(head -c 18 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9')"
export AHEM_SESSION_ENCRYPTION_KEY="$(head -c 32 /dev/urandom | base64)"
export AHEM_VAULT_KEYS_1="$(head -c 32 /dev/urandom | base64)"
export AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(head -c 32 /dev/urandom | base64)"
export AHEM_BOOTSTRAP_API_KEY="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=')"
compose=(docker compose -p "$project" -f deploy/compose.yaml)

mcp_pid=""
mcp_log=""
info_tmp=""
cleanup() {
  if [ -n "$mcp_pid" ] && kill -0 "$mcp_pid" 2> /dev/null; then
    kill "$mcp_pid" 2> /dev/null || true
    wait "$mcp_pid" 2> /dev/null || true
  fi
  [ -n "$mcp_log" ] && rm -f "$mcp_log"
  [ -n "$info_tmp" ] && rm -f "$info_tmp"
  "${compose[@]}" down -v > /dev/null 2>&1 || true
}
trap cleanup EXIT

if ! "${compose[@]}" up -d --no-build --wait --wait-timeout 120 > /dev/null 2>&1; then
  echo "The stack did not become healthy" >&2
  "${compose[@]}" ps >&2
  "${compose[@]}" logs --tail 80 >&2
  exit 1
fi

info_tmp=$(mktemp)
info_secs=$(curl -fsS -o "$info_tmp" -w '%{time_total}' -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" "http://127.0.0.1:$port/api/v1/info")
info=$(cat "$info_tmp")
info_latency=$(seconds_to_duration "$info_secs")
ready=$(curl -fsS "http://127.0.0.1:$port/q/health/ready" | tr -d '\n')

sleep 2
container=$("${compose[@]}" ps -q ahem)
startup_raw=$(docker logs "$container" 2>&1 | sed -n 's/.*started in \([0-9.]*s\).*/\1/p' | head -1)
startup=$(seconds_to_duration "$startup_raw")
pid=$(docker inspect -f '{{.State.Pid}}' "$container")
rss_kb=$(awk '/^VmRSS:/ {print $2}' "/proc/$pid/status" 2> /dev/null || true)
if [ -z "$rss_kb" ]; then
  rss_kb=$(sudo -n awk '/^VmRSS:/ {print $2}' "/proc/$pid/status")
fi
rss_bytes=$((rss_kb * 1024))
rss_fmt=$(format_bytes "$rss_bytes")
rss_pct=$(awk -v kb="$rss_kb" -v budget="$server_budget_mib" 'BEGIN { printf "%.1f%%", (kb / 1024) / budget * 100 }')

cli_times=()
cli_out=""
for _ in 1 2 3; do
  t0=$(date +%s%3N)
  cli_out=$("$cli_bin" version)
  t1=$(date +%s%3N)
  if ! printf '%s' "$cli_out" | grep -q '"version"'; then
    echo "CLI version command did not return JSON containing 'version': $cli_out" >&2
    exit 1
  fi
  cli_times+=($((t1 - t0)))
done
cli_median_ms=$(median_ms "${cli_times[@]}")
cli_duration=$(format_duration_ms "$cli_median_ms")

cli_max_rss="n/a"
if [ -x /usr/bin/time ]; then
  cli_rss_kb=$(/usr/bin/time -f '%M' "$cli_bin" version 2>&1 > /dev/null | tail -1 | tr -dc '0-9' || true)
  if [ -n "$cli_rss_kb" ]; then
    cli_max_rss=$(format_bytes "$((cli_rss_kb * 1024))")
  fi
fi

server_code_area=$(read_build_stat "$server_stats" "code_area")
server_image_heap=$(read_build_stat "$server_stats" "image_heap")
cli_code_area=$(read_build_stat "$cli_stats" "code_area")
cli_image_heap=$(read_build_stat "$cli_stats" "image_heap")
mcp_code_area=$(read_build_stat "$mcp_stats" "code_area")
mcp_image_heap=$(read_build_stat "$mcp_stats" "image_heap")

mcp_log=$(mktemp)
AHEM_MCP_HTTP_PORT="$mcp_port" AHEM_MCP_SERVER_URL="http://127.0.0.1:$port" \
  "$mcp_bin" > "$mcp_log" 2>&1 &
mcp_pid=$!

mcp_ready_ok=0
for _ in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:$mcp_port/q/health/ready" > /dev/null 2>&1; then
    mcp_ready_ok=1
    break
  fi
  if ! kill -0 "$mcp_pid" 2> /dev/null; then
    break
  fi
  sleep 0.5
done
if [ "$mcp_ready_ok" != "1" ]; then
  echo "ahem-mcp did not become healthy" >&2
  cat "$mcp_log" >&2
  exit 1
fi

mcp_ready_secs=$(curl -fsS -o /dev/null -w '%{time_total}' "http://127.0.0.1:$mcp_port/q/health/ready")
mcp_ready_latency=$(seconds_to_duration "$mcp_ready_secs")
mcp_startup_raw=$(sed -n 's/.*started in \([0-9.]*s\).*/\1/p' "$mcp_log" | head -1)
mcp_startup=$(seconds_to_duration "$mcp_startup_raw")
mcp_rss_kb=$(awk '/^VmRSS:/ {print $2}' "/proc/$mcp_pid/status" 2> /dev/null || true)
mcp_rss_fmt=$([ -n "$mcp_rss_kb" ] && format_bytes "$((mcp_rss_kb * 1024))" || echo "n/a")
kill "$mcp_pid" 2> /dev/null || true
wait "$mcp_pid" 2> /dev/null || true
mcp_pid=""

report=$(cat <<TABLE
### Native footprint ($(uname -m))

#### ahem-server (native binary + container)

| Measure | Value |
| --- | --- |
| Native executable | $(format_bytes "$(stat -c %s "$server_bin")") |
| Container image | $(format_bytes "$(docker image inspect -f '{{.Size}}' "$image")") |
| Startup time (Quarkus log, Flyway migrations and bootstrap included) | ${startup} |
| First \`GET /api/v1/info\` latency | ${info_latency} |
| Resident memory after startup (VmRSS) | ${rss_fmt} (${rss_pct} of ${server_budget_mib} MiB budget) |
| Native code area (build stats) | ${server_code_area} |
| Native image heap (build stats) | ${server_image_heap} |

#### ahem-cli (native binary)

| Measure | Value |
| --- | --- |
| Native executable | $(format_bytes "$(stat -c %s "$cli_bin")") |
| \`ahem version\` runtime (median of 3 runs) | ${cli_duration} |
| Peak memory (MaxRSS) | ${cli_max_rss} |
| Native code area (build stats) | ${cli_code_area} |
| Native image heap (build stats) | ${cli_image_heap} |

#### ahem-mcp (native binary)

| Measure | Value |
| --- | --- |
| Native executable | $(format_bytes "$(stat -c %s "$mcp_bin")") |
| Startup time (Quarkus log) | ${mcp_startup} |
| First \`GET /q/health/ready\` latency | ${mcp_ready_latency} |
| Resident memory after startup (VmRSS) | ${mcp_rss_fmt} |
| Native code area (build stats) | ${mcp_code_area} |
| Native image heap (build stats) | ${mcp_image_heap} |

#### Library modules (shared JARs compiled into server, CLI and MCP, no standalone binary)

| Module | Artifact | Size |
| --- | --- | --- |
| \`ahem-api\` | \`$([ -n "$api_jar" ] && basename "$api_jar" || echo "n/a")\` | ${api_jar_size} |
| \`ahem-kit\` | \`$([ -n "$kit_jar" ] && basename "$kit_jar" || echo "n/a")\` | ${kit_jar_size} |

\`GET /api/v1/info\` answered: \`$info\`

\`GET /q/health/ready\` answered: \`$ready\`
TABLE
)

echo "$report"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  echo "$report" >> "$GITHUB_STEP_SUMMARY"
fi
