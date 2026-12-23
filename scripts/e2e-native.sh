#!/usr/bin/env bash
# End-to-end native integration scenario:
# Runs against the native ahem-server container (built with -Dahem.test.clock-control.enabled=true),
# the native ahem-cli binary, the native ahem-mcp binary, PostgreSQL 18, and a WireMock container
# stubbing X, LinkedIn, Instagram, and YouTube.
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
repo_root=$(cd -- "$script_dir/.." && pwd)

image="${AHEM_E2E_IMAGE:-ahem:e2e-native}"
cli_bin="${AHEM_CLI_BIN:-$(ls "$repo_root"/ahem-cli/target/*-runner | head -1)}"
mcp_bin="${AHEM_MCP_BIN:-$(ls "$repo_root"/ahem-mcp/target/*-runner | head -1)}"
project="ahem-e2e-$$"
net_name="${project}-net"
backend_name="${project}-backend"
server_port="${AHEM_E2E_PORT:-18180}"
mcp_port="${AHEM_E2E_MCP_PORT:-18181}"
wiremock_port="${AHEM_E2E_WIREMOCK_PORT:-18182}"
series_slug="native-e2e-series"
fixture_dir="$repo_root/e2e/fixture-kit/$series_slug"
golden_csv="$repo_root/e2e/golden-metrics.csv"

pg_password="e2e-$(head -c 16 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9' | head -c 20)"
runtime_password="e2e-$(head -c 16 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9' | head -c 20)"
session_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
vault_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
media_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
api_key="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n')"
admin_user="admin"
admin_pass="e2e-admin-pass-12345"
# Argon2id PHC hash of admin_pass. Empty by default, which skips the Web UI check.
admin_hash="${AHEM_E2E_ADMIN_HASH:-}"

tmp_dir=$(mktemp -d)
mcp_pid=""
pg_cid=""
wm_cid=""
srv_cid=""

cleanup() {
  if [ -n "$mcp_pid" ] && kill -0 "$mcp_pid" 2>/dev/null; then
    kill "$mcp_pid" 2>/dev/null || true
    wait "$mcp_pid" 2>/dev/null || true
  fi
  [ -n "$srv_cid" ] && docker rm -f "$srv_cid" >/dev/null 2>&1 || true
  [ -n "$wm_cid" ] && docker rm -f "$wm_cid" >/dev/null 2>&1 || true
  [ -n "$pg_cid" ] && docker rm -f "$pg_cid" >/dev/null 2>&1 || true
  docker network rm "$net_name" "$backend_name" >/dev/null 2>&1 || true
  rm -rf "$tmp_dir"
}
trap cleanup EXIT

log() {
  printf '[e2e-native] %s\n' "$*"
}

report_failure() {
  local net="$1" step="$2" status="$3" body_file="$4" detail
  detail=$(sed -n 's/.*"detail"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$body_file" 2>/dev/null | head -1 || true)
  if [ -z "$detail" ]; then
    detail=$(head -c 300 "$body_file" 2>/dev/null | tr '\n' ' ' || true)
  fi
  printf '[e2e-native] FAILED network=%s step="%s" HTTP %s: %s\n' "$net" "$step" "$status" "$detail" >&2
}

if ! docker image inspect "$image" >/dev/null 2>&1; then
  log "Building native server container image $image"
  docker build -q -f "$repo_root/ahem-server/src/main/docker/Dockerfile.native-micro" -t "$image" "$repo_root/ahem-server" >/dev/null
fi

log "Checking that the server image has no shell"
if docker run --rm --entrypoint /bin/sh "$image" -c true >/dev/null 2>&1; then
  echo "[e2e-native] FAILED: the server image runs /bin/sh" >&2
  exit 1
fi

docker network create "$net_name" >/dev/null
docker network create --internal "$backend_name" >/dev/null

log "Starting PostgreSQL 18"
pg_cid=$(docker run -d --name "${project}-postgres" --network "$backend_name" --network-alias postgres \
  --memory 512m \
  -e POSTGRES_DB=ahem -e POSTGRES_USER=ahem -e "POSTGRES_PASSWORD=$pg_password" \
  -e AHEM_DB_RUNTIME_USER=ahem_app -e "AHEM_DB_RUNTIME_PASSWORD=$runtime_password" \
  -v "$repo_root/deploy/postgres:/docker-entrypoint-initdb.d:ro" \
  postgres:18 postgres -c shared_buffers=128MB -c max_connections=20 -c work_mem=4MB -c maintenance_work_mem=32MB -c effective_cache_size=256MB)

for _ in $(seq 1 60); do
  if docker exec "$pg_cid" pg_isready -h 127.0.0.1 -U ahem -d ahem >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

log "Starting WireMock stub server for X, LinkedIn, Instagram, and YouTube"
wm_cid=$(docker run -d --name "${project}-wiremock" --network "$net_name" --network-alias wiremock \
  -p "127.0.0.1:${wiremock_port}:8080" \
  wiremock/wiremock:3.13.0 --global-response-templating)

for _ in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:${wiremock_port}/__admin/health" >/dev/null 2>&1; then
    break
  fi
  sleep 0.5
done

stub() {
  curl -fsS -X POST -H "Content-Type: application/json" \
    -d "$1" "http://127.0.0.1:${wiremock_port}/__admin/mappings" >/dev/null
}

# X OAuth + Publishing + Metrics stubs
stub '{"request":{"method":"POST","urlPath":"/2/oauth2/token","basicAuthCredentials":{"username":"e2e-x-client","password":"e2e-x-secret"}},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"x-access-token","refresh_token":"x-refresh-token","expires_in":7200,"scope":"tweet.read tweet.write users.read offline.access","token_type":"bearer"}}}'
stub '{"request":{"method":"GET","urlPath":"/2/users/me"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":{"id":"x-user-1","username":"e2e_x","name":"E2E X"}}}}'
stub '{"request":{"method":"POST","urlPath":"/2/tweets"},"response":{"status":201,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":{"id":"1900000000000000001","text":"ok"}}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/2/tweets.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"id":"1900000000000000001","public_metrics":{"impression_count":1500,"like_count":45,"reply_count":6,"retweet_count":14,"bookmark_count":15},"non_public_metrics":{"impression_count":1500,"user_profile_clicks":18,"url_link_clicks":9}}]}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/2/users/[^/]+/tweets.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[]}}}'

# LinkedIn OAuth + Image/Document/Video Publishing stubs
stub '{"request":{"method":"POST","urlPath":"/oauth/v2/accessToken"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"li-access-token","expires_in":5184000,"scope":"openid profile w_member_social"}}}'
stub '{"request":{"method":"GET","urlPath":"/v2/userinfo"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"sub":"li-user-1","name":"E2E LinkedIn"}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/images"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"value":{"uploadUrl":"http://wiremock:8080/upload/linkedin-image","image":"urn:li:image:e2e-img-1"}}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/linkedin-image"},"response":{"status":201}}'
stub '{"request":{"method":"POST","urlPath":"/rest/documents"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"value":{"uploadUrl":"http://wiremock:8080/upload/linkedin-doc","document":"urn:li:document:e2e-doc-1"}}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/linkedin-doc"},"response":{"status":201}}'
stub '{"request":{"method":"POST","urlPath":"/rest/videos","queryParameters":{"action":{"equalTo":"initializeUpload"}}},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"value":{"video":"urn:li:video:e2e-vid-1","uploadToken":"tok-1","uploadInstructions":[{"uploadUrl":"http://wiremock:8080/upload/linkedin-video","firstByte":0,"lastByte":701}]}}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/linkedin-video"},"response":{"status":200,"headers":{"ETag":"\"etag-part-1\""}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/videos","queryParameters":{"action":{"equalTo":"finalizeUpload"}}},"response":{"status":200}}'
stub '{"request":{"method":"GET","urlPathPattern":"/rest/videos/.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"status":"AVAILABLE"}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/posts"},"response":{"status":201,"headers":{"x-restli-id":"urn:li:share:e2e-post-1"}}}'

# Instagram OAuth + Carousel/Reel Publishing + Insights stubs
stub '{"request":{"method":"POST","urlPath":"/oauth/access_token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"access_token":"ig-short-token","user_id":"17841400000000001"}]}}}'
stub '{"request":{"method":"GET","urlPath":"/access_token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"ig-long-token","token_type":"bearer","expires_in":5184000}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/me"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"17841400000000001","user_id":"17841400000000001","username":"e2e_ig","account_type":"BUSINESS"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/.*/content_publishing_limit"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"quota_usage":0,"config":{"quota_total":50,"quota_duration":86400}}]}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/[^/]+/media"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[]}}}'
stub '{"request":{"method":"POST","urlPathPattern":"/v[0-9.]+/.*/media$"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-container-1"}}}'
stub '{"scenarioName":"instagram-publish","requiredScenarioState":"Started","newScenarioState":"carousel-published","request":{"method":"POST","urlPathPattern":"/v[0-9.]+/.*/media_publish"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-1"}}}'
stub '{"scenarioName":"instagram-publish","requiredScenarioState":"carousel-published","newScenarioState":"reel-published","request":{"method":"POST","urlPathPattern":"/v[0-9.]+/.*/media_publish"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-2"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-container-.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-container-1","status_code":"FINISHED"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-1/insights"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"name":"views","values":[{"value":1200}]},{"name":"likes","values":[{"value":85}]},{"name":"comments","values":[{"value":12}]},{"name":"shares","values":[{"value":7}]},{"name":"saved","values":[{"value":36}]},{"name":"profile_visits","values":[{"value":24}]},{"name":"follows","values":[{"value":5}]}]}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-2/insights"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"name":"views","values":[{"value":2400}]},{"name":"likes","values":[{"value":140}]},{"name":"comments","values":[{"value":19}]},{"name":"shares","values":[{"value":12}]},{"name":"saved","values":[{"value":48}]}]}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-1$"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-1","permalink":"https://instagram.com/p/e2e1"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-2$"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-2","permalink":"https://instagram.com/p/e2e2"}}}'
stub '{"request":{"method":"GET","urlPath":"/refresh_access_token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"ig-long-token","token_type":"bearer","expires_in":5184000}}}'

# YouTube / Google OAuth + Upload + Metrics stubs
stub '{"request":{"method":"POST","urlPath":"/token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"yt-access-token","refresh_token":"yt-refresh-token","expires_in":3600,"scope":"https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly","token_type":"Bearer"}}}'
stub '{"request":{"method":"GET","urlPath":"/youtube/v3/channels"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"items":[{"id":"UCe2echannel1","snippet":{"title":"E2E YouTube","customUrl":"@e2e_yt"}}]}}}'
stub '{"request":{"method":"POST","urlPath":"/upload/youtube/v3/videos"},"response":{"status":200,"headers":{"Location":"http://wiremock:8080/upload/youtube-resumable"}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/youtube-resumable"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"yt-short-1"}}}'
stub '{"request":{"method":"GET","urlPath":"/youtube/v3/videos"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"items":[{"id":"yt-short-1","status":{"uploadStatus":"processed","privacyStatus":"public"},"processingDetails":{"processingStatus":"succeeded"},"statistics":{"viewCount":"3100","likeCount":"210","commentCount":"15"}}]}}}'

log "Starting native ahem-server container"
srv_env=(
  -e QUARKUS_DATASOURCE_JDBC_URL="jdbc:postgresql://postgres:5432/ahem"
  -e QUARKUS_DATASOURCE_USERNAME="ahem_app"
  -e "QUARKUS_DATASOURCE_PASSWORD=$runtime_password"
  -e AHEM_DB_MIGRATION_USER="ahem"
  -e "AHEM_DB_MIGRATION_PASSWORD=$pg_password"
  -e QUARKUS_DATASOURCE_JDBC_MAX_SIZE=8
  -e "AHEM_BOOTSTRAP_API_KEY=$api_key"
  -e "AHEM_ADMIN_USERNAME=$admin_user"
  -e "QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY=$session_key"
  -e "AHEM_VAULT_KEYS_1=$vault_key"
  -e AHEM_VAULT_ACTIVE_KEY_VERSION=1
  -e AHEM_PUBLIC_BASE_URL="http://ahem:8080"
  -e "AHEM_PUBLIC_MEDIA_SIGNING_KEY=$media_key"
  -e AHEM_SECURITY_TOTP_REQUIRED=false
  -e AHEM_SCHEDULER_POLL_INTERVAL=1s
  -e AHEM_PUBLISHING_GRACE_PERIOD=PT0S
  -e AHEM_CALENDAR_MIN_LEAD_TIME=7m
  -e AHEM_MEDIA_MIN_FREE_SPACE=1M
  -e AHEM_METRICS_POLL_INTERVAL=2s
  -e AHEM_NETWORKS_X_ENABLED=true
  -e AHEM_NETWORKS_X_CLIENT_ID=e2e-x-client
  -e AHEM_NETWORKS_X_CLIENT_SECRET=e2e-x-secret
  -e AHEM_NETWORKS_LINKEDIN_ENABLED=true
  -e AHEM_NETWORKS_LINKEDIN_CLIENT_ID=e2e-li-client
  -e AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET=e2e-li-secret
  -e AHEM_NETWORKS_INSTAGRAM_ENABLED=true
  -e AHEM_NETWORKS_INSTAGRAM_CLIENT_ID=e2e-ig-client
  -e AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET=e2e-ig-secret
  -e AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL=1s
  -e AHEM_NETWORKS_YOUTUBE_ENABLED=true
  -e AHEM_NETWORKS_YOUTUBE_CLIENT_ID=e2e-yt-client
  -e AHEM_NETWORKS_YOUTUBE_CLIENT_SECRET=e2e-yt-secret
  -e QUARKUS_REST_CLIENT_X_API_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_X_MEDIA_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_LINKEDIN_OAUTH_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_LINKEDIN_API_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_LINKEDIN_UPLOAD_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_INSTAGRAM_OAUTH_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_INSTAGRAM_GRAPH_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_GOOGLE_OAUTH_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_YOUTUBE_API_URL=http://wiremock:8080
  -e QUARKUS_REST_CLIENT_YOUTUBE_ANALYTICS_API_URL=http://wiremock:8080
)
if [ -n "$admin_hash" ]; then
  srv_env+=(-e "AHEM_ADMIN_PASSWORD_HASH=$admin_hash")
fi
for name in AHEM_SECURITY_RATE_LIMIT_API_401_PER_MINUTE AHEM_SECURITY_RATE_LIMIT_API_401_INSTANCE_PER_MINUTE; do
  if [ -n "${!name:-}" ]; then
    srv_env+=(-e "$name")
  fi
done

srv_cid=$(docker create --name "${project}-ahem" --network "$net_name" --network-alias ahem \
  --memory 512m \
  --read-only --tmpfs /tmp:size=64m --cap-drop ALL --security-opt no-new-privileges:true \
  -p "127.0.0.1:${server_port}:8080" \
  "${srv_env[@]}" \
  "$image")
docker network connect "$backend_name" "$srv_cid"
docker start "$srv_cid" >/dev/null

base_url="http://127.0.0.1:${server_port}"
ready_ok=0
for _ in $(seq 1 120); do
  if docker exec "$srv_cid" /work/healthcheck >/dev/null 2>&1; then
    ready_ok=1
    break
  fi
  sleep 0.5
done
if [ "$ready_ok" != "1" ]; then
  echo "ahem-server did not become ready" >&2
  docker logs --tail 100 "$srv_cid" >&2
  exit 1
fi

log "Checking that the server reaches WireMock and that PostgreSQL cannot open an outbound connection"
wm_address=$(docker inspect --format "{{(index .NetworkSettings.Networks \"$net_name\").IPAddress}}" "$wm_cid")
# The server image has no shell, so the connection is opened by a second container that shares the network
# namespace of the one under test.
opens_wiremock() {
  timeout 15 docker run --rm --network "container:$1" --entrypoint bash postgres:18 \
    -c 'exec 3<>"/dev/tcp/$0/8080"' "$wm_address" >/dev/null 2>&1
}
if ! opens_wiremock "$srv_cid"; then
  echo "[e2e-native] FAILED: ahem-server cannot connect to WireMock at $wm_address" >&2
  exit 1
fi
if opens_wiremock "$pg_cid"; then
  echo "[e2e-native] FAILED: PostgreSQL opened a connection outside the internal network" >&2
  exit 1
fi

log "Checking that the runtime database role cannot delete audit events or run DDL"
runtime_sql() {
  docker exec -e "PGPASSWORD=$runtime_password" "$pg_cid" \
    psql -v ON_ERROR_STOP=1 -v VERBOSITY=verbose -h 127.0.0.1 -U ahem_app -d ahem -c "$1" 2>&1
}
if ! runtime_sql 'select count(*) from audit_event' >/dev/null; then
  echo "[e2e-native] FAILED: the runtime role cannot read audit_event" >&2
  exit 1
fi
for statement in 'delete from audit_event' 'create table privilege_probe (id integer)'; do
  if output=$(runtime_sql "$statement"); then
    echo "[e2e-native] FAILED: the runtime role was allowed to run: $statement" >&2
    exit 1
  fi
  if ! grep -q '42501' <<<"$output"; then
    echo "[e2e-native] FAILED: unexpected error for: $statement: $output" >&2
    exit 1
  fi
done

log "Verifying test clock control endpoint is enabled in E2E build"
clock_status=$(curl -sS -o "$tmp_dir/clock.json" -w '%{http_code}' \
  -H "Authorization: Bearer $api_key" "$base_url/api/v1/test/clock") || true
if [ "$clock_status" != "200" ]; then
  report_failure "server" "GET /api/v1/test/clock" "$clock_status" "$tmp_dir/clock.json"
  echo "[e2e-native] The clock endpoint exists only in images built with -Dahem.test.clock-control.enabled=true" >&2
  exit 1
fi

connect_network() {
  local net="$1" status auth_url state
  local connect_file="$tmp_dir/connect-$net.json"
  local callback_file="$tmp_dir/callback-$net.body"
  status=$(curl -sS -o "$connect_file" -w '%{http_code}' -X POST \
    -H "Authorization: Bearer $api_key" "$base_url/api/v1/accounts/connect/$net") || true
  if [ "$status" != "200" ]; then
    report_failure "$net" "start connect" "$status" "$connect_file"
    return 1
  fi
  auth_url=$(sed -n 's/.*"authorizationUrl"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$connect_file")
  state=$(printf '%s' "$auth_url" | sed -n 's/.*[?&]state=\([^&"]*\).*/\1/p')
  if [ -z "$state" ]; then
    report_failure "$net" "read OAuth state from authorizationUrl" "$status" "$connect_file"
    return 1
  fi
  status=$(curl -sS -o "$callback_file" -w '%{http_code}' \
    "$base_url/oauth/callback/$net?code=e2e-code-$net&state=$state") || true
  if [ "$status" != "303" ] && [ "$status" != "200" ]; then
    report_failure "$net" "OAuth callback" "$status" "$callback_file"
    return 1
  fi
  log "Connected $net"
}

log "Connecting all four accounts via fake OAuth callbacks"
connect_failures=()
for net in x linkedin instagram youtube; do
  connect_network "$net" || connect_failures+=("$net")
done
if [ "${#connect_failures[@]}" -gt 0 ]; then
  echo "[e2e-native] OAuth connect failed for: ${connect_failures[*]}" >&2
  docker logs --tail 100 "$srv_cid" >&2
  exit 1
fi

export AHEM_SERVER="$base_url"
export AHEM_API_KEY="$api_key"

log "Asking the native CLI for help"
"$cli_bin" --help > "$tmp_dir/help.txt"

start_date=$(date -u -d "+1 day" +%Y-%m-%d 2>/dev/null || date -u -v+1d +%Y-%m-%d)
log "Importing 3-day fixture kit via native CLI (start=$start_date)"
"$cli_bin" kit import "$fixture_dir" --start "$start_date" > "$tmp_dir/import.json"

log "Validating calendar via native CLI"
"$cli_bin" calendar validate "$series_slug" > "$tmp_dir/calendar-validate.json"

log "Reading the publishing rules via native CLI"
"$cli_bin" rules > "$tmp_dir/rules.json"
if ! grep -q "PT7M" "$tmp_dir/rules.json"; then
  echo "ahem rules does not show the server's configured minimum lead time" >&2
  cat "$tmp_dir/rules.json" >&2
  exit 1
fi

log "Approving all publications in $series_slug via native CLI"
"$cli_bin" pub approve --series "$series_slug" --yes --force --made-for-kids unset > "$tmp_dir/approve.json"

epoch_of() {
  date -u -d "$1" +%s
}

clock_now_epoch() {
  local now_iso
  now_iso=$(curl -fsS -H "Authorization: Bearer $api_key" "$base_url/api/v1/test/clock" \
    | { grep -o '"now":"[^"]*"' || true; } | cut -d'"' -f4)
  if [ -z "$now_iso" ]; then
    echo "Could not read the test clock from $base_url/api/v1/test/clock" >&2
    exit 1
  fi
  epoch_of "$now_iso"
}

advance_clock_to() {
  local target_epoch=$1 now_epoch
  now_epoch=$(clock_now_epoch)
  if [ "$target_epoch" -le "$now_epoch" ]; then
    return 0
  fi
  curl -fsS -X POST -H "Authorization: Bearer $api_key" -H "Content-Type: application/json" \
    -d "{\"seconds\":$((target_epoch - now_epoch))}" "$base_url/api/v1/test/clock/advance" >/dev/null
}

list_series_publications() {
  "$cli_bin" pub list --series "$series_slug" --size 100 --output json
}

publication_rows() {
  printf '%s' "$1" | { grep -o '"status":"[^"]*","scheduledAt":"[^"]*"' || true; } \
    | while IFS= read -r pair; do
        printf '%s %s\n' "$(printf '%s' "$pair" | cut -d'"' -f4)" \
          "$(epoch_of "$(printf '%s' "$pair" | cut -d'"' -f8)")"
      done
}

fail_publish_phase() {
  echo "$1" >&2
  list_series_publications >&2 || true
  docker logs --tail 100 "$srv_cid" >&2 || true
  exit 1
}

wait_until_published_through() {
  local through_epoch=$1 attempt pubs_json rows pending
  for attempt in $(seq 1 300); do
    pubs_json=$(list_series_publications)
    rows=$(publication_rows "$pubs_json")
    if printf '%s\n' "$rows" | awk '$1 == "NEEDS_ATTENTION" || $1 == "FAILED" { found = 1 } END { exit !found }'; then
      fail_publish_phase "A publication needs attention while waiting for the slots up to $(date -u -d "@$through_epoch" +%FT%TZ)"
    fi
    pending=$(printf '%s\n' "$rows" \
      | awk -v through="$through_epoch" '$2 <= through && $1 != "PUBLISHED" { count++ } END { print count + 0 }')
    if [ "$pending" -eq 0 ]; then
      return 0
    fi
    sleep 1
  done
  fail_publish_phase "Publications scheduled up to $(date -u -d "@$through_epoch" +%FT%TZ) did not reach PUBLISHED in time"
}

log "Publishing the fixture kit slot by slot on the test clock"
pubs_json=$(list_series_publications)
rows=$(publication_rows "$pubs_json")
total=$(printf '%s\n' "$rows" | awk 'NF { count++ } END { print count + 0 }')
if [ "$total" -ne 7 ]; then
  fail_publish_phase "Expected 7 scheduled publications in $series_slug, found $total"
fi
slots=$(printf '%s\n' "$rows" | awk 'NF { print $2 }' | sort -n -u)
while IFS= read -r slot_epoch; do
  log "Moving the test clock to one minute after the slot at $(date -u -d "@$slot_epoch" +%FT%TZ)"
  advance_clock_to "$((slot_epoch + 60))"
  wait_until_published_through "$slot_epoch"
done <<< "$slots"
log "All 7 publications published across X, LinkedIn, Instagram, and YouTube"

log "Advancing test clock by 49 hours for metrics collection"
curl -fsS -X POST -H "Authorization: Bearer $api_key" -H "Content-Type: application/json" \
  -d '{"duration":"PT49H"}' "$base_url/api/v1/test/clock/advance" >/dev/null

wait_for_polled_metrics() {
  local attempt polled
  for attempt in $(seq 1 90); do
    "$cli_bin" metrics csv "$series_slug" --out "$tmp_dir/polled-metrics.csv"
    polled=$(awk -F, 'NR > 1 && (tolower($2) == "x" || tolower($2) == "instagram" || tolower($2) == "youtube") && $7 != "" { count++ } END { print count + 0 }' \
      "$tmp_dir/polled-metrics.csv")
    if [ "$polled" -ge 4 ]; then
      return 0
    fi
    sleep 1
  done
  cat "$tmp_dir/polled-metrics.csv" >&2 || true
  fail_publish_phase "Expected 4 X, Instagram and YouTube rows with likes in the metrics CSV after the 49 hour jump, found $polled"
}
wait_for_polled_metrics

publication_id_for_format() {
  printf '%s' "$1" \
    | grep -o "\"id\":\"[^\"]*\",\"postId\":[^,]*,\"accountId\":[^,]*,\"network\":[^,]*,\"format\":\"$2\"" \
    | sed 's/^"id":"\([^"]*\)".*/\1/' || true
}

log "Recording manual LinkedIn metrics via native CLI"
linkedin_json=$("$cli_bin" pub list --series "$series_slug" --network LINKEDIN --output json)
linkedin_document_id=$(publication_id_for_format "$linkedin_json" LINKEDIN_DOCUMENT)
linkedin_video_id=$(publication_id_for_format "$linkedin_json" LINKEDIN_VIDEO)
linkedin_post_id=$(publication_id_for_format "$linkedin_json" LINKEDIN_POST)
if [ -z "$linkedin_document_id" ] || [ -z "$linkedin_video_id" ] || [ -z "$linkedin_post_id" ]; then
  echo "Could not find the LinkedIn document, video and image publications in $series_slug" >&2
  exit 1
fi
"$cli_bin" metrics set "$linkedin_document_id" --impressions 950 --likes 64 --comments 9 --reposts 11 \
  --saves 19 --note "e2e manual" >/dev/null
"$cli_bin" metrics set "$linkedin_video_id" --impressions 800 --likes 52 --comments 8 --reposts 6 \
  --saves 16 --video-views 540 --note "e2e manual" >/dev/null
"$cli_bin" metrics set "$linkedin_post_id" --impressions 500 --likes 30 --comments 4 --reposts 2 \
  --saves 10 --note "e2e manual" >/dev/null

log "Exporting series metrics CSV via native CLI"
"$cli_bin" metrics csv "$series_slug" --out "$tmp_dir/actual-metrics.csv"
awk -F, 'BEGIN{OFS=","} NR==1{print; next} {$4="<TIMESTAMP>"; print}' "$tmp_dir/actual-metrics.csv" > "$tmp_dir/normalized-metrics.csv"
if [ -f "$golden_csv" ]; then
  head -1 "$tmp_dir/normalized-metrics.csv" | diff -u <(head -1 "$golden_csv") -
  if ! diff -u <(tail -n +2 "$golden_csv" | sort) <(tail -n +2 "$tmp_dir/normalized-metrics.csv" | sort); then
    echo "Metrics CSV rows differ from e2e/golden-metrics.csv" >&2
    exit 1
  fi
  actual_rows=$(($(wc -l < "$tmp_dir/normalized-metrics.csv") - 1))
  if [ "$actual_rows" -lt 7 ]; then
    echo "Expected at least 7 rows in metrics CSV, got $actual_rows" >&2
    cat "$tmp_dir/normalized-metrics.csv" >&2
    exit 1
  fi
fi

log "Seeding a second user whose role ceiling is editor, with an API key that asks for approver"
second_key="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n')"
second_key_hash=$(printf '%s' "$second_key" | sha256sum | cut -d' ' -f1)
docker exec -i -e "PGPASSWORD=$pg_password" "$pg_cid" \
  psql -q -v ON_ERROR_STOP=1 -h 127.0.0.1 -U ahem -d ahem >/dev/null <<SQL
with second as (
  insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts, instance_role,
      role_ceiling, status, created_at, updated_at)
  values (gen_random_uuid(), 'e2e-second', 'no-password-sign-in', false, 1, 0, 'USER', 'EDITOR', 'ACTIVE', now(), now())
  returning id)
insert into api_key (id, owner_user_id, name, key_hash, prefix, roles, created_at)
select gen_random_uuid(), id, 'e2e-second', '$second_key_hash', '${second_key:0:12}', 'APPROVER', now() from second;
SQL

second_config="$tmp_dir/second/config.json"
export AHEM_E2E_SECOND_KEY="$second_key"
AHEM_CONFIG="$second_config" "$cli_bin" config profile set second --server "$base_url" \
  --api-key-env AHEM_E2E_SECOND_KEY >/dev/null

as_second() {
  AHEM_CONFIG="$second_config" "$cli_bin" "$@" --profile second
}

fail_isolation() {
  echo "[e2e-native] FAILED isolation: $1" >&2
  cat "$tmp_dir/second.out" >&2 || true
  exit 1
}

expect_second_refused() {
  local status="$1"
  shift
  if as_second "$@" > "$tmp_dir/second.out" 2>&1; then
    fail_isolation "the second user was allowed: ahem $*"
  fi
  if ! grep -q "\"status\":$status" "$tmp_dir/second.out"; then
    fail_isolation "expected HTTP $status for the second user: ahem $*"
  fi
}

log "Checking with the native CLI that the second user sees and changes nothing of the first"
as_second whoami > "$tmp_dir/second.out"
grep -q '"username":"e2e-second"' "$tmp_dir/second.out" || fail_isolation "a profile did not act as the second user"
for listing in "accounts list" "series list" "pub list" "media list" "tasks list"; do
  read -r -a words <<<"$listing"
  "$cli_bin" "${words[@]}" > "$tmp_dir/first.out"
  as_second "${words[@]}" > "$tmp_dir/second.out"
  if [ "${words[0]}" != "tasks" ] && ! grep -q '"id"' "$tmp_dir/first.out"; then
    fail_isolation "ahem $listing shows the first user nothing, so this check proves nothing"
  fi
  if grep -q '"id"' "$tmp_dir/second.out"; then
    fail_isolation "ahem $listing shows rows to the second user"
  fi
done
expect_second_refused 404 series get "$series_slug"
expect_second_refused 404 pub get "$linkedin_post_id"
expect_second_refused 404 pub cancel "$linkedin_post_id"
expect_second_refused 404 metrics csv "$series_slug"
expect_second_refused 404 pub approve "$linkedin_post_id" --yes
approve_status=$(curl -sS -o "$tmp_dir/second.out" -w '%{http_code}' -X POST \
  -H "Authorization: Bearer $second_key" "$base_url/api/v1/publications/$linkedin_post_id/approve?version=0") || true
if [ "$approve_status" != "403" ]; then
  fail_isolation "a key asking for approver under an editor ceiling got HTTP $approve_status on approve"
fi
"$cli_bin" pub get "$linkedin_post_id" | grep -q '"status":"PUBLISHED"' \
  || fail_isolation "the publication of the first user changed"

log "Checking with the native CLI that the first user sees nothing of the second"
series_status=$(curl -sS -o "$tmp_dir/second.out" -w '%{http_code}' -X POST \
  -H "Authorization: Bearer $second_key" -H "Content-Type: application/json" \
  -d '{"slug":"e2e-second-series","title":"Second user series"}' "$base_url/api/v1/series") || true
if [ "$series_status" != "201" ] && [ "$series_status" != "200" ]; then
  fail_isolation "the second user could not create a series: HTTP $series_status"
fi
as_second series list > "$tmp_dir/second.out"
grep -q 'e2e-second-series' "$tmp_dir/second.out" || fail_isolation "the second user does not see their own series"
"$cli_bin" series list > "$tmp_dir/first.out"
if grep -q 'e2e-second-series' "$tmp_dir/first.out"; then
  fail_isolation "the administrator lists a series of the second user"
fi
if "$cli_bin" series get e2e-second-series > "$tmp_dir/second.out" 2>&1; then
  fail_isolation "the administrator read a series of the second user"
fi
grep -q '"status":404' "$tmp_dir/second.out" || fail_isolation "expected HTTP 404 for a series of another user"

log "Running the native CLI commands for users, developer apps and settings"
"$cli_bin" admin users list > "$tmp_dir/first.out"
grep -q 'e2e-second' "$tmp_dir/first.out" || fail_isolation "admin users list does not show the second user"
"$cli_bin" admin invitations list >/dev/null
"$cli_bin" me network-apps list >/dev/null
"$cli_bin" me settings show | grep -q 'webhookConfigured' || fail_isolation "me settings show did not answer"
"$cli_bin" me settings set --x-monthly-budget 10 | grep -q '"xMonthlyBudgetUsd":10' \
  || fail_isolation "me settings set did not store the budget"

if [ -n "$mcp_bin" ] && [ -x "$mcp_bin" ]; then
  log "Starting native ahem-mcp and verifying Streamable HTTP MCP session"
  AHEM_MCP_HTTP_PORT="$mcp_port" AHEM_MCP_SERVER_URL="$base_url" \
    "$mcp_bin" > "$tmp_dir/mcp.log" 2>&1 &
  mcp_pid=$!
  mcp_ready=0
  for _ in $(seq 1 60); do
    if curl -fsS "http://127.0.0.1:${mcp_port}/q/health/ready" >/dev/null 2>&1; then
      mcp_ready=1
      break
    fi
    sleep 0.5
  done
  if [ "$mcp_ready" != "1" ]; then
    echo "ahem-mcp did not become ready on port $mcp_port" >&2
    cat "$tmp_dir/mcp.log" >&2
    exit 1
  fi
  mcp_headers="$tmp_dir/mcp-headers.txt"
  curl -fsS -D "$mcp_headers" -X POST \
    -H "Authorization: Bearer $api_key" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"ahem-e2e","version":"1.0"}}}' \
    "http://127.0.0.1:${mcp_port}/mcp" > "$tmp_dir/mcp-init.out"
  mcp_session=$(awk 'tolower($1)=="mcp-session-id:"{print $2}' "$mcp_headers" | tr -d '\r')
  mcp_call_headers=(-H "Authorization: Bearer $api_key" -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream")
  if [ -n "$mcp_session" ]; then
    mcp_call_headers+=(-H "Mcp-Session-Id: $mcp_session")
  fi
  curl -fsS -X POST "${mcp_call_headers[@]}" \
    -d "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"list_publications\",\"arguments\":{\"series\":\"$series_slug\"}}}" \
    "http://127.0.0.1:${mcp_port}/mcp" > "$tmp_dir/mcp-pubs.out"
  if ! grep -q "PUBLISHED" "$tmp_dir/mcp-pubs.out"; then
    echo "MCP list_publications returned no PUBLISHED publication for $series_slug" >&2
    cat "$tmp_dir/mcp-pubs.out" >&2
    exit 1
  fi
  curl -fsS -X POST "${mcp_call_headers[@]}" \
    -d '{"jsonrpc":"2.0","id":3,"method":"resources/read","params":{"uri":"ahem://rules/calendar"}}' \
    "http://127.0.0.1:${mcp_port}/mcp" > "$tmp_dir/mcp-rules.out"
  if ! grep -q "PT7M" "$tmp_dir/mcp-rules.out"; then
    echo "MCP ahem://rules/calendar does not show the server's configured minimum lead time" >&2
    cat "$tmp_dir/mcp-rules.out" >&2
    exit 1
  fi

  log "Checking over MCP that the second user sees nothing of the first"
  curl -fsS -D "$mcp_headers" -X POST \
    -H "Authorization: Bearer $second_key" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"ahem-e2e","version":"1.0"}}}' \
    "http://127.0.0.1:${mcp_port}/mcp" > "$tmp_dir/second.out"
  second_session=$(awk 'tolower($1)=="mcp-session-id:"{print $2}' "$mcp_headers" | tr -d '\r')
  second_headers=(-H "Authorization: Bearer $second_key" -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream")
  if [ -n "$second_session" ]; then
    second_headers+=(-H "Mcp-Session-Id: $second_session")
  fi
  second_tool() {
    curl -fsS -X POST "${second_headers[@]}" \
      -d "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"$1\",\"arguments\":$2}}" \
      "http://127.0.0.1:${mcp_port}/mcp" > "$tmp_dir/second.out"
  }
  second_tool whoami '{}'
  grep -q 'e2e-second' "$tmp_dir/second.out" || fail_isolation "MCP whoami did not answer for the second user"
  second_tool list_publications '{}'
  grep -qE 'items[^a-z0-9]{1,6}\[\]' "$tmp_dir/second.out" \
    || fail_isolation "MCP list_publications did not answer an empty list"
  if grep -q "PUBLISHED\|$linkedin_post_id" "$tmp_dir/second.out"; then
    fail_isolation "MCP list_publications shows rows of the first user"
  fi
  second_tool get_publication "{\"id\":\"$linkedin_post_id\"}"
  grep -q 'HTTP 404' "$tmp_dir/second.out" || fail_isolation "MCP get_publication did not answer 404"
  second_tool cancel_publication "{\"id\":\"$linkedin_post_id\"}"
  grep -q 'HTTP 404' "$tmp_dir/second.out" || fail_isolation "MCP cancel_publication did not answer 404"
  second_tool schedule_publication "{\"id\":\"$linkedin_post_id\",\"scheduledAt\":\"2100-01-05T10:00:00Z\"}"
  grep -q 'HTTP 404' "$tmp_dir/second.out" || fail_isolation "MCP schedule_publication did not answer 404"
  second_tool update_publication "{\"id\":\"$linkedin_post_id\",\"expectedVersion\":1,\"aiGenerated\":false}"
  grep -q 'HTTP 404' "$tmp_dir/second.out" || fail_isolation "MCP update_publication did not answer 404"
  "$cli_bin" pub get "$linkedin_post_id" | grep -q '"status":"PUBLISHED"' \
    || fail_isolation "the second user changed the publication of the first"
  kill "$mcp_pid" 2>/dev/null || true
  wait "$mcp_pid" 2>/dev/null || true
  mcp_pid=""
  log "MCP session verified"
fi

log "Deleting the second user with the native CLI"
second_id=$(docker exec -e "PGPASSWORD=$pg_password" "$pg_cid" \
  psql -tA -h 127.0.0.1 -U ahem -d ahem -c "select id from app_user where username = 'e2e-second'")
"$cli_bin" admin users delete "$second_id" --yes > "$tmp_dir/first.out"
grep -q '"deleted":' "$tmp_dir/first.out" || fail_isolation "admin users delete did not answer"
for attempt in $(seq 1 90); do
  "$cli_bin" admin users list > "$tmp_dir/first.out"
  grep -q 'e2e-second' "$tmp_dir/first.out" || break
  [ "$attempt" -lt 90 ] || fail_isolation "the second user was not deleted"
  sleep 2
done
if as_second whoami > "$tmp_dir/second.out" 2>&1; then
  fail_isolation "the key of a deleted user still works"
fi
grep -q '"status":401' "$tmp_dir/second.out" || fail_isolation "expected HTTP 401 for the key of a deleted user"

if [ -n "$admin_hash" ]; then
  log "Verifying Web UI login and calendar page"
  cookie_jar="$tmp_dir/cookies.txt"
  login_headers="$tmp_dir/login-headers.txt"
  login_status=$(curl -sS -c "$cookie_jar" -D "$login_headers" -o /dev/null -w '%{http_code}' -X POST \
    -d "j_username=$admin_user&j_password=$admin_pass" \
    "$base_url/ui/j_security_check") || true
  login_location=$(awk 'tolower($1)=="location:"{print $2}' "$login_headers" | tr -d '\r')
  if [ "$login_status" != "303" ] && [ "$login_status" != "302" ]; then
    echo "Web UI login failed (HTTP $login_status)" >&2
    exit 1
  fi
  if printf '%s' "$login_location" | grep -q '/ui/login'; then
    echo "Web UI login was refused (redirected to $login_location)" >&2
    exit 1
  fi
  cal_html=$(curl -fsS -b "$cookie_jar" "$base_url/ui/calendar?series=$series_slug")
  if ! printf '%s' "$cal_html" | grep -q "$series_slug"; then
    echo "Web UI calendar does not show series $series_slug" >&2
    exit 1
  fi
  log "Web UI calendar verified"
else
  log "Web UI check skipped: set AHEM_E2E_ADMIN_HASH to an Argon2id hash of the E2E admin password"
fi

if [ -n "${AHEM_E2E_HOOK:-}" ]; then
  log "Running $AHEM_E2E_HOOK against the running stack"
  AHEM_E2E_SERVER_CID="$srv_cid" AHEM_E2E_BASE_URL="$base_url" \
    AHEM_E2E_ADMIN_USERNAME="$admin_user" AHEM_E2E_ADMIN_PASSWORD="$admin_pass" \
    "$AHEM_E2E_HOOK"
fi

log "Native E2E scenario completed successfully"
