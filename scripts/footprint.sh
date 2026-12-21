#!/bin/sh
# Measures the footprint of Ahem: native executable sizes, container image size,
# startup time to first /q/health/ready on the management interface (read from
# inside the container, which is never published), resident memory after startup
# (and optionally after E2E and during a 300 MB streaming upload), optional JVM
# image comparison (its image needs bash), and CLI binary size + `ahem version`
# execution time.
#
# Requirements: docker, curl, and POSIX sh. Runs both in CI after
# `./mvnw -B verify -Dnative` and unchanged on an Orange Pi 5 (linux/arm64)
# against a published container image:
#
#   scripts/footprint.sh ghcr.io/omatheusmesmo/ahem:1.0.0
#
# Optional environment variables:
#   AHEM_JVM_IMAGE             JVM container image for side-by-side comparison
#   AHEM_FOOTPRINT_UPLOAD_TEST Set to "true" to run the 300 MB streaming upload test
#   AHEM_FOOTPRINT_UPLOAD_MB   Upload test size in MiB (default: 300)
#   AHEM_FOOTPRINT_E2E_CMD     Optional command to run against the live stack
#   AHEM_FOOTPRINT_REPORT      Optional path to write the Markdown report
#   AHEM_BUDGET_IMAGE_MIB      Fail if native container image exceeds this MiB
#   AHEM_BUDGET_STARTUP_MS     Fail if readiness startup exceeds this ms
#   AHEM_BUDGET_RSS_MIB        Fail if idle server RSS exceeds this MiB
#   AHEM_BUDGET_STACK_RSS_MIB  Fail if server + Postgres RSS exceeds this MiB
set -eu

image="${1:-ahem:footprint}"
project="ahem-footprint-$$"
port="${AHEM_FOOTPRINT_PORT:-18080}"
mcp_port="${AHEM_FOOTPRINT_MCP_PORT:-18081}"
jvm_port="${AHEM_FOOTPRINT_JVM_PORT:-18082}"
server_budget_mib=512
stack_budget_mib="${AHEM_BUDGET_STACK_RSS_MIB:-1024}"
upload_test="${AHEM_FOOTPRINT_UPLOAD_TEST:-false}"
upload_mb="${AHEM_FOOTPRINT_UPLOAD_MB:-300}"

now_ms() {
  ts=$(date +%s%3N 2>/dev/null || true)
  case "$ts" in
    *[!0-9]*|"")
      echo "$(($(date +%s) * 1000))"
      ;;
    *)
      echo "$ts"
      ;;
  esac
}

is_uint() {
  case "${1:-}" in
    ""|*[!0-9]*) return 1 ;;
    *) return 0 ;;
  esac
}

format_bytes() {
  bytes="${1:-}"
  if ! is_uint "$bytes"; then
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
  ms="${1:-}"
  case "$ms" in
    ""|*[!0-9.]*)
      echo "unknown"
      return
      ;;
  esac
  awk -v ms="$ms" 'BEGIN {
    if (ms < 1000) {
      printf "%.0f ms", ms
    } else {
      printf "%.2f s", ms / 1000
    }
  }'
}

seconds_to_ms() {
  raw="${1:-}"
  secs="${raw%s}"
  case "$secs" in
    ""|*[!0-9.]*)
      echo ""
      return
      ;;
  esac
  awk -v s="$secs" 'BEGIN { printf "%.0f", s * 1000 }'
}

seconds_to_duration() {
  ms=$(seconds_to_ms "${1:-}")
  if [ -z "$ms" ]; then
    echo "unknown"
    return
  fi
  format_duration_ms "$ms"
}

file_size_bytes() {
  path="${1:-}"
  if [ -z "$path" ] || [ ! -f "$path" ]; then
    echo ""
    return
  fi
  stat -c %s "$path" 2>/dev/null || wc -c < "$path" | tr -d ' '
}

find_first_file() {
  pattern="$1"
  for candidate in $pattern; do
    if [ -f "$candidate" ]; then
      echo "$candidate"
      return
    fi
  done
  echo ""
}

find_module_jar() {
  module="$1"
  for candidate in "$module"/target/"$module"-*.jar; do
    [ -f "$candidate" ] || continue
    case "$candidate" in
      *-sources.jar|*-tests.jar|*-javadoc.jar|*/original-*) continue ;;
    esac
    echo "$candidate"
    return
  done
  echo ""
}

read_build_stat() {
  stats_file="${1:-}"
  field="${2:-}"
  if [ -z "$stats_file" ] || [ ! -f "$stats_file" ]; then
    echo "n/a"
    return
  fi
  val=$(awk -v target="\"$field\"" '
    $0 ~ target { in_section = 1 }
    in_section && /"bytes"/ {
      sub(/.*"bytes"[[:space:]]*:[[:space:]]*/, "")
      sub(/[^0-9].*/, "")
      if (length($0) > 0) {
        print $0
        exit
      }
    }
  ' "$stats_file" 2>/dev/null || true)
  if ! is_uint "$val"; then
    echo "n/a"
    return
  fi
  format_bytes "$val"
}

parse_docker_mem_to_bytes() {
  raw="${1:-}"
  token=$(printf '%s' "$raw" | awk '{print $1}')
  awk -v s="$token" 'BEGIN {
    if (s == "") exit 1
    num = s
    gsub(/[^0-9.]/, "", num)
    unit = s
    gsub(/[0-9.]/, "", unit)
    if (num == "") exit 1
    mult = 1
    if (unit == "KiB" || unit == "kB" || unit == "KB") mult = 1024
    else if (unit == "MiB" || unit == "MB") mult = 1048576
    else if (unit == "GiB" || unit == "GB") mult = 1073741824
    printf "%.0f", num * mult
  }' 2>/dev/null || echo ""
}

container_rss_bytes() {
  cid="${1:-}"
  if [ -z "$cid" ]; then
    echo ""
    return
  fi
  pid=$(docker inspect -f '{{.State.Pid}}' "$cid" 2>/dev/null || true)
  if is_uint "$pid" && [ "$pid" -gt 0 ] && [ -r "/proc/$pid/status" ]; then
    rss_kb=$(awk '/^VmRSS:/ {print $2}' "/proc/$pid/status" 2>/dev/null || true)
    if is_uint "$rss_kb"; then
      echo "$((rss_kb * 1024))"
      return
    fi
  fi
  mem_raw=$(docker stats --no-stream --format '{{.MemUsage}}' "$cid" 2>/dev/null || true)
  parse_docker_mem_to_bytes "$mem_raw"
}

random_token() {
  bytes="$1"
  head -c "$bytes" /dev/urandom | base64 | tr -d '\n'
}

# The management interface listens on loopback inside the container and is never published, so the
# server is read from inside it. The probe needs bash in the image (bash's /dev/tcp, no curl).
management_get() {
  docker exec "$1" bash -c '
    exec 3<>"/dev/tcp/127.0.0.1/${QUARKUS_MANAGEMENT_PORT:-9000}" || exit 1
    printf "GET %s HTTP/1.0\r\nHost: localhost\r\n\r\n" "$1" >&3
    read -r _ status _ <&3
    [ "$status" = "200" ] || exit 1
    while IFS= read -r line <&3 && [ -n "${line%?}" ]; do :; done
    IFS= read -r -d "" body <&3; printf "%s\n" "$body"
  ' management-get "$2"
}

wait_ready_ms() {
  cid="$1"
  start_ms="$2"
  i=0
  while [ "$i" -lt 240 ]; do
    if management_get "$cid" /q/health/ready >/dev/null 2>&1; then
      end_ms=$(now_ms)
      echo "$((end_ms - start_ms))"
      return 0
    fi
    i=$((i + 1))
    sleep 0.25 2>/dev/null || sleep 1
  done
  return 1
}

if [ "${FOOTPRINT_LIB_ONLY:-0}" = "1" ]; then
  return 0 2>/dev/null || exit 0
fi

server_bin="${AHEM_SERVER_BIN:-$(find_first_file 'ahem-server/target/*-runner')}"
cli_bin="${AHEM_CLI_BIN:-$(find_first_file 'ahem-cli/target/*-runner')}"
mcp_bin="${AHEM_MCP_BIN:-$(find_first_file 'ahem-mcp/target/*-runner')}"

server_stats=$(find_first_file 'ahem-server/target/*-native-image-source-jar/*-build-output-stats.json')
cli_stats=$(find_first_file 'ahem-cli/target/*-native-image-source-jar/*-build-output-stats.json')
mcp_stats=$(find_first_file 'ahem-mcp/target/*-native-image-source-jar/*-build-output-stats.json')

api_jar=$(find_module_jar "ahem-api")
kit_jar=$(find_module_jar "ahem-kit")
api_jar_size=$(format_bytes "$(file_size_bytes "$api_jar")")
kit_jar_size=$(format_bytes "$(file_size_bytes "$kit_jar")")

if [ -n "$server_bin" ] && [ -f "ahem-server/src/main/docker/Dockerfile.native-micro" ] && [ "$image" = "ahem:footprint" ]; then
  docker build -q -f ahem-server/src/main/docker/Dockerfile.native-micro -t "$image" ahem-server >/dev/null
elif ! docker image inspect "$image" >/dev/null 2>&1; then
  docker pull -q "$image" >/dev/null
fi

image_bytes=$(docker image inspect -f '{{.Size}}' "$image")
image_fmt=$(format_bytes "$image_bytes")
server_bin_fmt=$(format_bytes "$(file_size_bytes "$server_bin")")

export AHEM_IMAGE="$image"
export AHEM_HTTP_PORT="$port"
export POSTGRES_PASSWORD="footprint-$(head -c 18 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9' | head -c 24)"
export AHEM_SESSION_ENCRYPTION_KEY="$(random_token 32)"
export AHEM_VAULT_KEYS_1="$(random_token 32)"
export AHEM_PUBLIC_MEDIA_SIGNING_KEY="$(random_token 32)"
export AHEM_BOOTSTRAP_API_KEY="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n')"

use_compose=0
if [ -f "deploy/compose.yaml" ]; then
  use_compose=1
fi

mcp_pid=""
mcp_log=""
info_tmp=""
upload_tmp=""
upload_resp=""
jvm_cid=""
pg_cid=""
ahem_cid=""
net_name="${project}-net"

cleanup() {
  if [ -n "$mcp_pid" ] && kill -0 "$mcp_pid" 2>/dev/null; then
    kill "$mcp_pid" 2>/dev/null || true
    wait "$mcp_pid" 2>/dev/null || true
  fi
  [ -n "$mcp_log" ] && rm -f "$mcp_log"
  [ -n "$info_tmp" ] && rm -f "$info_tmp"
  [ -n "$upload_tmp" ] && rm -f "$upload_tmp"
  [ -n "$upload_resp" ] && rm -f "$upload_resp"
  [ -n "$jvm_cid" ] && docker rm -f "$jvm_cid" >/dev/null 2>&1 || true
  if [ "$use_compose" = "1" ]; then
    docker compose -p "$project" -f deploy/compose.yaml down -v >/dev/null 2>&1 || true
  else
    [ -n "$ahem_cid" ] && docker rm -f "$ahem_cid" >/dev/null 2>&1 || true
    [ -n "$pg_cid" ] && docker rm -f "$pg_cid" >/dev/null 2>&1 || true
    docker network rm "$net_name" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

if [ "$use_compose" = "1" ]; then
  if ! docker compose -p "$project" -f deploy/compose.yaml up -d --no-build --wait --wait-timeout 120 postgres >/dev/null 2>&1; then
    echo "PostgreSQL did not become healthy" >&2
    docker compose -p "$project" -f deploy/compose.yaml logs --tail 60 postgres >&2
    exit 1
  fi
  pg_cid=$(docker compose -p "$project" -f deploy/compose.yaml ps -q postgres)
  t_start=$(now_ms)
  docker compose -p "$project" -f deploy/compose.yaml up -d --no-build ahem >/dev/null 2>&1
  ahem_cid=$(docker compose -p "$project" -f deploy/compose.yaml ps -q ahem)
else
  docker network create "$net_name" >/dev/null
  pg_cid=$(docker run -d --name "${project}-postgres" --network "$net_name" --network-alias postgres \
    --memory 512m \
    -e POSTGRES_DB=ahem -e POSTGRES_USER=ahem -e "POSTGRES_PASSWORD=$POSTGRES_PASSWORD" \
    postgres:18 postgres -c shared_buffers=128MB -c max_connections=20 -c work_mem=4MB -c maintenance_work_mem=32MB -c effective_cache_size=256MB)
  i=0
  pg_ready=0
  while [ "$i" -lt 60 ]; do
    if docker exec "$pg_cid" pg_isready -U ahem -d ahem >/dev/null 2>&1; then
      pg_ready=1
      break
    fi
    i=$((i + 1))
    sleep 1
  done
  if [ "$pg_ready" != "1" ]; then
    echo "PostgreSQL did not become healthy" >&2
    docker logs --tail 60 "$pg_cid" >&2
    exit 1
  fi
  t_start=$(now_ms)
  ahem_cid=$(docker run -d --name "${project}-ahem" --network "$net_name" \
    --memory 512m \
    -p "127.0.0.1:${port}:8080" \
    -e QUARKUS_DATASOURCE_JDBC_URL="jdbc:postgresql://postgres:5432/ahem" \
    -e QUARKUS_DATASOURCE_USERNAME="ahem" \
    -e "QUARKUS_DATASOURCE_PASSWORD=$POSTGRES_PASSWORD" \
    -e QUARKUS_DATASOURCE_JDBC_MAX_SIZE=8 \
    -e "AHEM_BOOTSTRAP_API_KEY=$AHEM_BOOTSTRAP_API_KEY" \
    -e "QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY=$AHEM_SESSION_ENCRYPTION_KEY" \
    -e "AHEM_VAULT_KEYS_1=$AHEM_VAULT_KEYS_1" \
    -e AHEM_VAULT_ACTIVE_KEY_VERSION=1 \
    -e AHEM_PUBLIC_BASE_URL="http://127.0.0.1:${port}" \
    -e "AHEM_PUBLIC_MEDIA_SIGNING_KEY=$AHEM_PUBLIC_MEDIA_SIGNING_KEY" \
    "$image")
fi

ready_ms=$(wait_ready_ms "$ahem_cid" "$t_start") || {
  echo "ahem-server did not become ready" >&2
  docker logs --tail 80 "$ahem_cid" >&2
  exit 1
}
ready_fmt=$(format_duration_ms "$ready_ms")

info_tmp=$(mktemp)
info_secs=$(curl -fsS -o "$info_tmp" -w '%{time_total}' -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" "http://127.0.0.1:$port/api/v1/info")
info=$(cat "$info_tmp")
info_latency=$(seconds_to_duration "$info_secs")
ready=$(management_get "$ahem_cid" /q/health/ready | tr -d '\n')

sleep 2
startup_raw=$(docker logs "$ahem_cid" 2>&1 | sed -n 's/.*started in \([0-9.]*s\).*/\1/p' | head -1)
startup_log_ms=$(seconds_to_ms "$startup_raw")
startup_fmt=$(seconds_to_duration "$startup_raw")
if [ "$startup_fmt" = "unknown" ]; then
  startup_fmt="$ready_fmt"
fi

rss_bytes=$(container_rss_bytes "$ahem_cid")
pg_rss_bytes=$(container_rss_bytes "$pg_cid")
rss_fmt=$(format_bytes "$rss_bytes")
pg_rss_fmt=$(format_bytes "$pg_rss_bytes")
stack_rss_bytes=""
stack_rss_fmt="n/a"
rss_pct="n/a"
if is_uint "$rss_bytes"; then
  rss_pct=$(awk -v b="$rss_bytes" -v budget="$server_budget_mib" 'BEGIN { printf "%.1f%%", (b / 1048576) / budget * 100 }')
  if is_uint "$pg_rss_bytes"; then
    stack_rss_bytes=$((rss_bytes + pg_rss_bytes))
    stack_rss_fmt=$(format_bytes "$stack_rss_bytes")
  fi
fi

e2e_rss_fmt="skipped"
e2e_stack_rss_bytes=""
if [ -n "${AHEM_FOOTPRINT_E2E_CMD:-}" ]; then
  AHEM_SERVER_URL="http://127.0.0.1:$port" sh -c "$AHEM_FOOTPRINT_E2E_CMD"
  sleep 1
  e2e_srv=$(container_rss_bytes "$ahem_cid")
  e2e_pg=$(container_rss_bytes "$pg_cid")
  e2e_rss_fmt=$(format_bytes "$e2e_srv")
  if is_uint "$e2e_srv" && is_uint "$e2e_pg"; then
    e2e_stack_rss_bytes=$((e2e_srv + e2e_pg))
    e2e_rss_fmt="${e2e_rss_fmt} (stack: $(format_bytes "$e2e_stack_rss_bytes"))"
  fi
fi

upload_peak_fmt="skipped"
upload_cleanup_fmt="skipped"
upload_peak_stack_bytes=""
if [ "$upload_test" = "true" ]; then
  upload_tmp=$(mktemp)
  upload_resp=$(mktemp)
  printf '\000\000\000\024ftypisom\000\000\002\000isom\000\000\000\000mdat' > "$upload_tmp"
  dd if=/dev/zero bs=1048576 count="$upload_mb" >> "$upload_tmp" 2>/dev/null

  curl -fsS -X POST \
    -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" \
    -F "file=@${upload_tmp};filename=benchmark-${upload_mb}mb.mp4;type=video/mp4" \
    "http://127.0.0.1:$port/api/v1/media" > "$upload_resp" &
  curl_pid=$!

  peak_srv="${rss_bytes:-0}"
  peak_stack="${stack_rss_bytes:-0}"
  while kill -0 "$curl_pid" 2>/dev/null; do
    cur_srv=$(container_rss_bytes "$ahem_cid")
    cur_pg=$(container_rss_bytes "$pg_cid")
    if is_uint "$cur_srv" && [ "$cur_srv" -gt "$peak_srv" ]; then
      peak_srv="$cur_srv"
    fi
    if is_uint "$cur_srv" && is_uint "$cur_pg"; then
      cur_stack=$((cur_srv + cur_pg))
      if [ "$cur_stack" -gt "$peak_stack" ]; then
        peak_stack="$cur_stack"
      fi
    fi
    sleep 0.5 2>/dev/null || sleep 1
  done
  wait "$curl_pid"

  upload_peak_stack_bytes="$peak_stack"
  upload_peak_fmt="$(format_bytes "$peak_srv") (stack peak: $(format_bytes "$peak_stack"))"

  leftover_uploads=$(docker exec "$ahem_cid" sh -c 'ls -A /data/media/.uploads 2>/dev/null | wc -l' 2>/dev/null | tr -d ' ' || echo "unknown")
  if [ "$leftover_uploads" = "0" ]; then
    upload_cleanup_fmt="clean (0 leftover temp files)"
  else
    upload_cleanup_fmt="WARNING (${leftover_uploads} files in /data/media/.uploads)"
  fi

  asset_id=$(sed -n 's/.*"id"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$upload_resp" | head -1)
  if [ -n "$asset_id" ]; then
    curl -fsS -X DELETE -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" \
      "http://127.0.0.1:$port/api/v1/media/$asset_id" >/dev/null 2>&1 || true
  fi
  rm -f "$upload_tmp"
  upload_tmp=""
fi

jvm_section=""
if [ -n "${AHEM_JVM_IMAGE:-}" ]; then
  jvm_image="$AHEM_JVM_IMAGE"
  if ! docker image inspect "$jvm_image" >/dev/null 2>&1; then
    docker pull -q "$jvm_image" >/dev/null
  fi
  jvm_image_bytes=$(docker image inspect -f '{{.Size}}' "$jvm_image")
  jvm_net=$(docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$pg_cid" | awk '{print $1}')
  t_jvm_start=$(now_ms)
  jvm_cid=$(docker run -d --name "${project}-jvm" --network "$jvm_net" \
    --memory 512m \
    -p "127.0.0.1:${jvm_port}:8080" \
    -e QUARKUS_DATASOURCE_JDBC_URL="jdbc:postgresql://postgres:5432/ahem" \
    -e QUARKUS_DATASOURCE_USERNAME="ahem" \
    -e "QUARKUS_DATASOURCE_PASSWORD=$POSTGRES_PASSWORD" \
    -e QUARKUS_DATASOURCE_JDBC_MAX_SIZE=8 \
    -e "AHEM_BOOTSTRAP_API_KEY=$AHEM_BOOTSTRAP_API_KEY" \
    -e "QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY=$AHEM_SESSION_ENCRYPTION_KEY" \
    -e "AHEM_VAULT_KEYS_1=$AHEM_VAULT_KEYS_1" \
    -e AHEM_VAULT_ACTIVE_KEY_VERSION=1 \
    -e AHEM_PUBLIC_BASE_URL="http://127.0.0.1:${jvm_port}" \
    -e "AHEM_PUBLIC_MEDIA_SIGNING_KEY=$AHEM_PUBLIC_MEDIA_SIGNING_KEY" \
    "$jvm_image")
  jvm_ready_ms=$(wait_ready_ms "$jvm_cid" "$t_jvm_start")
  jvm_info_secs=$(curl -fsS -o /dev/null -w '%{time_total}' -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" "http://127.0.0.1:$jvm_port/api/v1/info")
  sleep 2
  jvm_rss_bytes=$(container_rss_bytes "$jvm_cid")
  docker rm -f "$jvm_cid" >/dev/null 2>&1 || true
  jvm_cid=""

  jvm_section="
#### Native vs JVM comparison

| Measure | Native (\`${image}\`) | JVM (\`${jvm_image}\`) |
| --- | --- | --- |
| Container image | ${image_fmt} | $(format_bytes "$jvm_image_bytes") |
| Readiness startup time | ${ready_fmt} | $(format_duration_ms "$jvm_ready_ms") |
| First \`GET /api/v1/info\` latency | ${info_latency} | $(seconds_to_duration "$jvm_info_secs") |
| Resident memory after startup | ${rss_fmt} | $(format_bytes "$jvm_rss_bytes") |"
fi

cli_bin_fmt="n/a"
cli_duration="n/a"
cli_max_rss="n/a"
if [ -n "$cli_bin" ] && [ -x "$cli_bin" ]; then
  cli_bin_fmt=$(format_bytes "$(file_size_bytes "$cli_bin")")
  t1_start=$(now_ms); cli_out=$("$cli_bin" version); t1=$(( $(now_ms) - t1_start ))
  if ! printf '%s' "$cli_out" | grep -q '"version"'; then
    echo "CLI version command did not return JSON containing 'version': $cli_out" >&2
    exit 1
  fi
  t2_start=$(now_ms); "$cli_bin" version >/dev/null; t2=$(( $(now_ms) - t2_start ))
  t3_start=$(now_ms); "$cli_bin" version >/dev/null; t3=$(( $(now_ms) - t3_start ))
  cli_median_ms=$(printf '%s\n%s\n%s\n' "$t1" "$t2" "$t3" | sort -n | sed -n '2p')
  cli_duration=$(format_duration_ms "$cli_median_ms")
  if [ -x /usr/bin/time ]; then
    cli_rss_kb=$(/usr/bin/time -f '%M' "$cli_bin" version 2>&1 >/dev/null | tail -1 | tr -dc '0-9' || true)
    if is_uint "$cli_rss_kb"; then
      cli_max_rss=$(format_bytes "$((cli_rss_kb * 1024))")
    fi
  fi
fi

mcp_bin_fmt="n/a"
mcp_startup="n/a"
mcp_ready_latency="n/a"
mcp_rss_fmt="n/a"
if [ -n "$mcp_bin" ] && [ -x "$mcp_bin" ]; then
  mcp_bin_fmt=$(format_bytes "$(file_size_bytes "$mcp_bin")")
  mcp_log=$(mktemp)
  AHEM_MCP_HTTP_PORT="$mcp_port" AHEM_MCP_SERVER_URL="http://127.0.0.1:$port" \
    "$mcp_bin" > "$mcp_log" 2>&1 &
  mcp_pid=$!

  mcp_ready_ok=0
  i=0
  while [ "$i" -lt 60 ]; do
    if curl -fsS "http://127.0.0.1:$mcp_port/q/health/ready" >/dev/null 2>&1; then
      mcp_ready_ok=1
      break
    fi
    if ! kill -0 "$mcp_pid" 2>/dev/null; then
      break
    fi
    i=$((i + 1))
    sleep 0.5 2>/dev/null || sleep 1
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
  if [ -r "/proc/$mcp_pid/status" ]; then
    mcp_rss_kb=$(awk '/^VmRSS:/ {print $2}' "/proc/$mcp_pid/status" 2>/dev/null || true)
    if is_uint "$mcp_rss_kb"; then
      mcp_rss_fmt=$(format_bytes "$((mcp_rss_kb * 1024))")
    fi
  fi
  kill "$mcp_pid" 2>/dev/null || true
  wait "$mcp_pid" 2>/dev/null || true
  mcp_pid=""
fi

server_code_area=$(read_build_stat "$server_stats" "code_area")
server_image_heap=$(read_build_stat "$server_stats" "image_heap")
cli_code_area=$(read_build_stat "$cli_stats" "code_area")
cli_image_heap=$(read_build_stat "$cli_stats" "image_heap")
mcp_code_area=$(read_build_stat "$mcp_stats" "code_area")
mcp_image_heap=$(read_build_stat "$mcp_stats" "image_heap")

report=$(cat <<TABLE
### Native footprint ($(uname -m), $(date -u +%Y-%m-%d))

#### ahem-server (native binary + container)

| Measure | Value |
| --- | --- |
| Native executable | ${server_bin_fmt} |
| Container image | ${image_fmt} |
| Startup time to management \`/q/health/ready\` | ${ready_fmt} |
| Startup time (Quarkus log, Flyway migrations and bootstrap included) | ${startup_fmt} |
| First \`GET /api/v1/info\` latency | ${info_latency} |
| Resident memory after startup (server) | ${rss_fmt} (${rss_pct} of ${server_budget_mib} MiB budget) |
| Resident memory after startup (PostgreSQL 18) | ${pg_rss_fmt} |
| Total stack resident memory (server + PostgreSQL) | ${stack_rss_fmt} (budget: ${stack_budget_mib} MiB) |
| Resident memory after E2E scenario | ${e2e_rss_fmt} |
| Peak memory during ${upload_mb} MiB streaming upload | ${upload_peak_fmt} |
| Upload temporary file cleanup | ${upload_cleanup_fmt} |
| Native code area (build stats) | ${server_code_area} |
| Native image heap (build stats) | ${server_image_heap} |
${jvm_section}

#### ahem-cli (native binary)

| Measure | Value |
| --- | --- |
| Native executable | ${cli_bin_fmt} |
| \`ahem version\` runtime (median of 3 runs) | ${cli_duration} |
| Peak memory (MaxRSS) | ${cli_max_rss} |
| Native code area (build stats) | ${cli_code_area} |
| Native image heap (build stats) | ${cli_image_heap} |

#### ahem-mcp (native binary)

| Measure | Value |
| --- | --- |
| Native executable | ${mcp_bin_fmt} |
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

Management \`GET /q/health/ready\` answered: \`$ready\`
TABLE
)

printf '%s\n' "$report"
if [ -n "${AHEM_FOOTPRINT_REPORT:-}" ]; then
  mkdir -p "$(dirname "$AHEM_FOOTPRINT_REPORT")"
  printf '%s\n' "$report" > "$AHEM_FOOTPRINT_REPORT"
fi
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  printf '%s\n' "$report" >> "$GITHUB_STEP_SUMMARY"
fi

budget_failed=0

if [ -n "${AHEM_BUDGET_IMAGE_MIB:-}" ] && is_uint "$image_bytes"; then
  limit_bytes=$((AHEM_BUDGET_IMAGE_MIB * 1048576))
  if [ "$image_bytes" -gt "$limit_bytes" ]; then
    echo "BUDGET EXCEEDED: container image $(format_bytes "$image_bytes") exceeds limit ${AHEM_BUDGET_IMAGE_MIB} MiB" >&2
    budget_failed=1
  fi
fi

if [ -n "${AHEM_BUDGET_STARTUP_MS:-}" ] && is_uint "$ready_ms"; then
  if [ "$ready_ms" -gt "$AHEM_BUDGET_STARTUP_MS" ]; then
    echo "BUDGET EXCEEDED: startup time ${ready_ms} ms exceeds limit ${AHEM_BUDGET_STARTUP_MS} ms" >&2
    budget_failed=1
  fi
fi

if [ -n "${AHEM_BUDGET_RSS_MIB:-}" ] && is_uint "$rss_bytes"; then
  limit_bytes=$((AHEM_BUDGET_RSS_MIB * 1048576))
  if [ "$rss_bytes" -gt "$limit_bytes" ]; then
    echo "BUDGET EXCEEDED: server RSS $(format_bytes "$rss_bytes") exceeds limit ${AHEM_BUDGET_RSS_MIB} MiB" >&2
    budget_failed=1
  fi
fi

if [ -n "${AHEM_BUDGET_STACK_RSS_MIB:-}" ] || [ "$upload_test" = "true" ] || [ -n "${AHEM_FOOTPRINT_E2E_CMD:-}" ]; then
  stack_limit_bytes=$((stack_budget_mib * 1048576))
  for sample in "$stack_rss_bytes" "$e2e_stack_rss_bytes" "$upload_peak_stack_bytes"; do
    if is_uint "$sample" && [ "$sample" -gt "$stack_limit_bytes" ]; then
      echo "BUDGET EXCEEDED: stack RSS $(format_bytes "$sample") exceeds limit ${stack_budget_mib} MiB" >&2
      budget_failed=1
    fi
  done
fi

if [ "$upload_test" = "true" ] && [ "$upload_cleanup_fmt" != "clean (0 leftover temp files)" ]; then
  echo "UPLOAD CLEANUP FAILED: $upload_cleanup_fmt" >&2
  budget_failed=1
fi

exit "$budget_failed"
