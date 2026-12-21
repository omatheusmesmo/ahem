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
server_port="${AHEM_E2E_PORT:-18180}"
mcp_port="${AHEM_E2E_MCP_PORT:-18181}"
wiremock_port="${AHEM_E2E_WIREMOCK_PORT:-18182}"
series_slug="native-e2e-series"
fixture_dir="$repo_root/e2e/fixture-kit/$series_slug"
golden_csv="$repo_root/e2e/golden-metrics.csv"

pg_password="e2e-$(head -c 16 /dev/urandom | base64 | tr -dc 'a-zA-Z0-9' | head -c 20)"
session_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
vault_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
media_key="$(head -c 32 /dev/urandom | base64 | tr -d '\n')"
api_key="ahm_$(head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n')"
admin_user="admin"
admin_pass="e2e-admin-pass-12345"
# Precomputed Argon2id PHC hash for e2e-admin-pass-12345 (overridable via AHEM_E2E_ADMIN_HASH)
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
  docker network rm "$net_name" >/dev/null 2>&1 || true
  rm -rf "$tmp_dir"
}
trap cleanup EXIT

log() {
  printf '[e2e-native] %s\n' "$*"
}

if ! docker image inspect "$image" >/dev/null 2>&1; then
  log "Building native server container image $image"
  docker build -q -f "$repo_root/ahem-server/src/main/docker/Dockerfile.native-micro" -t "$image" "$repo_root/ahem-server" >/dev/null
fi

docker network create "$net_name" >/dev/null

log "Starting PostgreSQL 18"
pg_cid=$(docker run -d --name "${project}-postgres" --network "$net_name" --network-alias postgres \
  --memory 512m \
  -e POSTGRES_DB=ahem -e POSTGRES_USER=ahem -e "POSTGRES_PASSWORD=$pg_password" \
  postgres:18 postgres -c shared_buffers=128MB -c max_connections=20 -c work_mem=4MB -c maintenance_work_mem=32MB -c effective_cache_size=256MB)

for _ in $(seq 1 60); do
  if docker exec "$pg_cid" pg_isready -U ahem -d ahem >/dev/null 2>&1; then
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
stub '{"request":{"method":"POST","urlPath":"/2/oauth2/token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"x-access-token","refresh_token":"x-refresh-token","expires_in":7200,"scope":"tweet.read tweet.write users.read offline.access","token_type":"bearer"}}}'
stub '{"request":{"method":"GET","urlPath":"/2/users/me"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":{"id":"x-user-1","username":"e2e_x","name":"E2E X"}}}}'
stub '{"request":{"method":"POST","urlPath":"/2/tweets"},"response":{"status":201,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":{"id":"1900000000000000001","text":"ok"}}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/2/tweets.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"id":"1900000000000000001","public_metrics":{"impression_count":1500,"like_count":45,"reply_count":6,"retweet_count":14,"bookmark_count":15},"non_public_metrics":{"impression_count":1500,"user_profile_clicks":18,"url_link_clicks":9}}]}}}'

# LinkedIn OAuth + Document/Video Publishing stubs
stub '{"request":{"method":"POST","urlPath":"/oauth/v2/accessToken"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"li-access-token","expires_in":5184000,"scope":"openid profile w_member_social"}}}'
stub '{"request":{"method":"GET","urlPath":"/v2/userinfo"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"sub":"li-user-1","name":"E2E LinkedIn"}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/documents"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"value":{"uploadUrl":"http://wiremock:8080/upload/linkedin-doc","document":"urn:li:document:e2e-doc-1"}}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/linkedin-doc"},"response":{"status":201}}'
stub '{"request":{"method":"POST","urlPath":"/rest/videos","queryParameters":{"action":{"equalTo":"initializeUpload"}}},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"value":{"video":"urn:li:video:e2e-vid-1","uploadToken":"tok-1","uploadInstructions":[{"uploadUrl":"http://wiremock:8080/upload/linkedin-video","firstByte":0,"lastByte":1048575}]}}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/linkedin-video"},"response":{"status":200,"headers":{"ETag":"\"etag-part-1\""}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/videos","queryParameters":{"action":{"equalTo":"finalizeUpload"}}},"response":{"status":200}}'
stub '{"request":{"method":"GET","urlPathPattern":"/rest/videos/.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"status":"AVAILABLE"}}}'
stub '{"request":{"method":"POST","urlPath":"/rest/posts"},"response":{"status":201,"headers":{"x-restli-id":"urn:li:share:e2e-post-1"}}}'

# Instagram OAuth + Carousel/Reel Publishing + Insights stubs
stub '{"request":{"method":"POST","urlPath":"/oauth/access_token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"access_token":"ig-short-token","user_id":"17841400000000001"}]}}}'
stub '{"request":{"method":"GET","urlPath":"/access_token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"ig-long-token","token_type":"bearer","expires_in":5184000}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/me"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"17841400000000001","user_id":"17841400000000001","username":"e2e_ig"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/.*/content_publishing_limit"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"quota_usage":0,"config":{"quota_total":50,"quota_duration":86400}}]}}}'
stub '{"request":{"method":"POST","urlPathPattern":"/v[0-9.]+/.*/media$"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-container-1"}}}'
stub '{"request":{"method":"POST","urlPathPattern":"/v[0-9.]+/.*/media_publish"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-1"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-container-.*"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-container-1","status_code":"FINISHED"}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-.*/insights"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"data":[{"name":"views","values":[{"value":1200}]},{"name":"likes","values":[{"value":85}]},{"name":"comments","values":[{"value":12}]},{"name":"shares","values":[{"value":7}]},{"name":"saved","values":[{"value":36}]},{"name":"profile_visits","values":[{"value":24}]},{"name":"follows","values":[{"value":5}]}]}}}'
stub '{"request":{"method":"GET","urlPathPattern":"/v[0-9.]+/ig-media-1$"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"ig-media-1","permalink":"https://instagram.com/p/e2e1"}}}'

# YouTube / Google OAuth + Upload + Metrics stubs
stub '{"request":{"method":"POST","urlPath":"/token"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"access_token":"yt-access-token","refresh_token":"yt-refresh-token","expires_in":3600,"scope":"https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly","token_type":"Bearer"}}}'
stub '{"request":{"method":"GET","urlPath":"/youtube/v3/channels"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"items":[{"id":"UCe2echannel1","snippet":{"title":"E2E YouTube","customUrl":"@e2e_yt"}}]}}}'
stub '{"request":{"method":"POST","urlPath":"/upload/youtube/v3/videos"},"response":{"status":200,"headers":{"Location":"http://wiremock:8080/upload/youtube-resumable"}}}'
stub '{"request":{"method":"PUT","urlPath":"/upload/youtube-resumable"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"id":"yt-short-1"}}}'
stub '{"request":{"method":"GET","urlPath":"/youtube/v3/videos"},"response":{"status":200,"headers":{"Content-Type":"application/json"},"jsonBody":{"items":[{"id":"yt-short-1","status":{"uploadStatus":"processed","privacyStatus":"public"},"processingDetails":{"processingStatus":"succeeded"},"statistics":{"viewCount":"3100","likeCount":"210","commentCount":"15"}}]}}}'

log "Starting native ahem-server container"
srv_env=(
  -e QUARKUS_DATASOURCE_JDBC_URL="jdbc:postgresql://postgres:5432/ahem"
  -e QUARKUS_DATASOURCE_USERNAME="ahem"
  -e "QUARKUS_DATASOURCE_PASSWORD=$pg_password"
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

srv_cid=$(docker run -d --name "${project}-ahem" --network "$net_name" --network-alias ahem \
  --memory 512m \
  -p "127.0.0.1:${server_port}:8080" \
  "${srv_env[@]}" \
  "$image")

base_url="http://127.0.0.1:${server_port}"
ready_ok=0
for _ in $(seq 1 120); do
  if docker exec "$srv_cid" /work/healthcheck.sh >/dev/null 2>&1; then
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

log "Verifying test clock control endpoint is enabled in E2E build"
curl -fsS -H "Authorization: Bearer $api_key" "$base_url/api/v1/test/clock" >/dev/null

log "Connecting all four accounts via fake OAuth callbacks"
for net in x linkedin instagram youtube; do
  connect_json=$(curl -fsS -X POST -H "Authorization: Bearer $api_key" "$base_url/api/v1/accounts/connect/$net")
  auth_url=$(printf '%s' "$connect_json" | sed -n 's/.*"authorizationUrl"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')
  state=$(printf '%s' "$auth_url" | sed -n 's/.*[?&]state=\([^&"]*\).*/\1/p')
  if [ -z "$state" ]; then
    echo "Failed to extract OAuth state for $net from: $connect_json" >&2
    exit 1
  fi
  cb_status=$(curl -sS -o /dev/null -w '%{http_code}' "$base_url/oauth/callback/$net?code=e2e-code-$net&state=$state")
  if [ "$cb_status" != "303" ] && [ "$cb_status" != "200" ]; then
    echo "OAuth callback failed for $net (HTTP $cb_status)" >&2
    docker logs --tail 60 "$srv_cid" >&2
    exit 1
  fi
done

export AHEM_SERVER="$base_url"
export AHEM_API_KEY="$api_key"

start_date=$(date -u -d "+1 day" +%Y-%m-%d 2>/dev/null || date -u -v+1d +%Y-%m-%d)
log "Importing 2-day fixture kit via native CLI (start=$start_date)"
"$cli_bin" kit import "$fixture_dir" --start "$start_date" > "$tmp_dir/import.json"

log "Validating calendar via native CLI"
"$cli_bin" calendar validate "$series_slug" > "$tmp_dir/calendar-validate.json"

log "Approving all publications in $series_slug via native CLI"
"$cli_bin" pub approve --series "$series_slug" --yes --force > "$tmp_dir/approve.json"

log "Advancing test clock by 3 days so dispatcher publishes across all 4 networks"
curl -fsS -X POST -H "Authorization: Bearer $api_key" -H "Content-Type: application/json" \
  -d '{"duration":"P3D"}' "$base_url/api/v1/test/clock/advance" >/dev/null

published_ok=0
for _ in $(seq 1 90); do
  pubs_json=$("$cli_bin" pub list --series "$series_slug" --output json)
  published_count=$(printf '%s' "$pubs_json" | grep -o '"status"[[:space:]]*:[[:space:]]*"PUBLISHED"' | wc -l | tr -d ' ')
  if [ "$published_count" -ge 6 ]; then
    published_ok=1
    break
  fi
  sleep 1
done
if [ "$published_ok" != "1" ]; then
  echo "Not all 6 publications reached PUBLISHED state" >&2
  "$cli_bin" pub list --series "$series_slug" --output json >&2
  docker logs --tail 100 "$srv_cid" >&2
  exit 1
fi
log "All 6 publications published across X, LinkedIn, Instagram, and YouTube"

log "Advancing test clock by 49 hours for metrics collection"
curl -fsS -X POST -H "Authorization: Bearer $api_key" -H "Content-Type: application/json" \
  -d '{"duration":"PT49H"}' "$base_url/api/v1/test/clock/advance" >/dev/null
sleep 4

log "Exporting series metrics CSV via native CLI"
"$cli_bin" metrics csv "$series_slug" --out "$tmp_dir/actual-metrics.csv"
awk -F, 'BEGIN{OFS=","} NR==1{print; next} {$4="<TIMESTAMP>"; print}' "$tmp_dir/actual-metrics.csv" > "$tmp_dir/normalized-metrics.csv"
if [ -f "$golden_csv" ]; then
  head -1 "$tmp_dir/normalized-metrics.csv" | diff -u <(head -1 "$golden_csv") -
  actual_rows=$(($(wc -l < "$tmp_dir/normalized-metrics.csv") - 1))
  if [ "$actual_rows" -lt 6 ]; then
    echo "Expected at least 6 rows in metrics CSV, got $actual_rows" >&2
    cat "$tmp_dir/normalized-metrics.csv" >&2
    exit 1
  fi
fi

if [ -n "$mcp_bin" ] && [ -x "$mcp_bin" ]; then
  log "Starting native ahem-mcp and verifying Streamable HTTP MCP session"
  AHEM_MCP_HTTP_PORT="$mcp_port" AHEM_MCP_SERVER_URL="$base_url" \
    "$mcp_bin" > "$tmp_dir/mcp.log" 2>&1 &
  mcp_pid=$!
  for _ in $(seq 1 60); do
    if curl -fsS "http://127.0.0.1:${mcp_port}/q/health/ready" >/dev/null 2>&1; then
      break
    fi
    sleep 0.5
  done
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
  grep -q "PUBLISHED" "$tmp_dir/mcp-pubs.out"
  kill "$mcp_pid" 2>/dev/null || true
  wait "$mcp_pid" 2>/dev/null || true
  mcp_pid=""
  log "MCP session verified"
fi

if [ -n "$admin_hash" ]; then
  log "Verifying Web UI login and calendar page"
  cookie_jar="$tmp_dir/cookies.txt"
  login_status=$(curl -sS -c "$cookie_jar" -o /dev/null -w '%{http_code}' -X POST \
    -d "username=$admin_user&password=$admin_pass" \
    "$base_url/ui/j_security_check")
  if [ "$login_status" != "303" ] && [ "$login_status" != "302" ] && [ "$login_status" != "200" ]; then
    echo "Web UI login failed (HTTP $login_status)" >&2
    exit 1
  fi
  cal_html=$(curl -fsS -b "$cookie_jar" "$base_url/ui/calendar?series=$series_slug")
  printf '%s' "$cal_html" | grep -q "$series_slug"
  log "Web UI calendar verified"
fi

log "Native E2E scenario completed successfully"
