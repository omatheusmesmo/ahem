#!/usr/bin/env bash
# Runs against the stack that scripts/e2e-native.sh left running (its AHEM_E2E_HOOK): the anonymous
# path check, then the passive ZAP baseline scan without and with a signed-in web session.
# ZAP_IMAGE names the scanner image. Reports go to AHEM_ZAP_REPORT_DIR (default target/zap).
set -euo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
server_cid="${AHEM_E2E_SERVER_CID:?run this through AHEM_E2E_HOOK of scripts/e2e-native.sh}"
base_url="${AHEM_E2E_BASE_URL:?}"
admin_user="${AHEM_E2E_ADMIN_USERNAME:?}"
admin_pass="${AHEM_E2E_ADMIN_PASSWORD:?}"
zap_image="${ZAP_IMAGE:?set ZAP_IMAGE to the pinned ZAP image}"
report_dir="${AHEM_ZAP_REPORT_DIR:-$repo_root/target/zap}"
rules_file="$repo_root/e2e/zap/rules.tsv"
target="http://localhost:8080"

tmp_dir=$(mktemp -d)
trap 'rm -rf "$tmp_dir"' EXIT
failures=()

log() {
  printf '[zap] %s\n' "$*"
}

log "Checking which paths answer without credentials"
"$repo_root/scripts/check-anonymous-paths.sh" "$base_url" || failures+=("anonymous path check")

log "Checking that the management interface is not reachable over the container network"
application_reachable=0
for address in $(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}} {{end}}' "$server_cid"); do
  if curl -sS -o /dev/null --max-time 5 "http://$address:8080/ui/login" 2>/dev/null; then
    application_reachable=1
  fi
  if curl -sS -o /dev/null --max-time 5 "http://$address:9000/q/health/ready" 2>/dev/null; then
    echo "[zap] FAILED: the management interface answers on $address:9000" >&2
    failures+=("management interface exposed")
  fi
done
if [ "$application_reachable" != "1" ]; then
  echo "[zap] FAILED: the container addresses do not answer on 8080, so the 9000 check proves nothing" >&2
  failures+=("management check inconclusive")
fi

log "Signing in to the web UI"
login_status=$(curl -sS -o /dev/null -D "$tmp_dir/login-headers" -w '%{http_code}' -X POST \
  --data-urlencode "j_username=$admin_user" --data-urlencode "j_password=$admin_pass" \
  "$base_url/ui/j_security_check")
session=$(sed -n 's/^[Ss]et-[Cc]ookie:[[:space:]]*ahem-session=\([^;[:space:]]*\).*/\1/p' "$tmp_dir/login-headers" | head -1)
if [ -z "$session" ]; then
  echo "[zap] sign-in gave no session cookie (HTTP $login_status)" >&2
  exit 1
fi
if [ -n "${GITHUB_ACTIONS:-}" ]; then
  echo "::add-mask::$session"
fi

session_status() {
  printf 'header = "Cookie: ahem-session=%s"\n' "$session" \
    | curl -sS -K - -o /dev/null -w '%{http_code}' "$base_url/ui/dashboard"
}

if [ "$(session_status)" != "200" ]; then
  echo "[zap] the session cookie does not open the dashboard" >&2
  exit 1
fi

url_count=0

scan() {
  local name="$1" path="$2" dir="$report_dir/$1" status=0 gate=0
  shift 2
  rm -rf "$dir"
  mkdir -p "$dir"
  cp "$rules_file" "$dir/rules.tsv"
  chmod 0777 "$dir"
  chmod 0644 "$dir/rules.tsv"

  log "ZAP baseline scan: $name"
  docker run --rm --network "container:$server_cid" -v "$dir:/zap/wrk:rw" "$@" "$zap_image" \
    zap-baseline.py -t "$target$path" -c rules.tsv -J report.json -r report.html \
    -m 5 -T 15 -I --autooff \
    -z '-config spider.postform=false -config anticsrf.tokens.token(0).name=csrf-token -config anticsrf.tokens.token(0).enabled=true' \
    2>&1 | tee "$dir/zap.log" || status=$?

  url_count=$(sed -n 's/^Total of \([0-9][0-9]*\) URLs$/\1/p' "$dir/zap.log" | tail -1)
  url_count=${url_count:-0}

  if [ "$status" -ne 0 ] && [ "$status" -ne 1 ]; then
    echo "[zap] FAILED: the $name scan did not finish (exit $status)" >&2
    failures+=("$name scan did not finish")
    return
  fi
  "$repo_root/scripts/zap-gate.sh" "$dir/report.json" "$dir/rules.tsv" || gate=$?
  if [ "$status" -ne 0 ] || [ "$gate" -ne 0 ]; then
    failures+=("$name scan alerts")
  fi
}

scan unauthenticated /ui/login
anonymous_urls=$url_count

export ZAP_AUTH_HEADER_VALUE="ahem-session=$session"
scan authenticated /ui/dashboard \
  -e ZAP_AUTH_HEADER_VALUE -e ZAP_AUTH_HEADER=Cookie -e ZAP_AUTH_HEADER_SITE=localhost
unset ZAP_AUTH_HEADER_VALUE

if [ "$url_count" -le "$anonymous_urls" ]; then
  echo "[zap] FAILED: the signed-in scan saw $url_count URLs, the anonymous one $anonymous_urls" >&2
  failures+=("signed-in scan did not reach the signed-in pages")
fi
if [ "$(session_status)" != "200" ]; then
  echo "[zap] FAILED: the session ended during the scan" >&2
  failures+=("session ended during the scan")
fi

if [ "${#failures[@]}" -gt 0 ]; then
  printf '[zap] FAILED: %s\n' "${failures[@]}" >&2
  exit 1
fi
log "Anonymous paths and both baseline scans passed"
