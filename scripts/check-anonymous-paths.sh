#!/usr/bin/env bash
# Requests every path of a list without credentials and compares the status with the expected one.
# A failure prints the request, both statuses and, when the answer has them, Retry-After and Location.
# Usage: scripts/check-anonymous-paths.sh BASE_URL [LIST]
set -euo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
base_url="${1:?usage: check-anonymous-paths.sh BASE_URL [LIST]}"
list="${2:-$repo_root/e2e/anonymous-paths.tsv}"

headers=$(mktemp)
trap 'rm -f "$headers"' EXIT

resolve_versions() {
  local value="$1" name version
  while [[ "$value" =~ \$\{([a-z0-9.-]+\.version)\} ]]; do
    name="${BASH_REMATCH[1]}"
    version=$(sed -n "s:.*<${name}>\([^<]*\)</${name}>.*:\1:p" "$repo_root/ahem-server/pom.xml" | head -1)
    if [ -z "$version" ]; then
      echo "[anonymous-paths] no property $name in ahem-server/pom.xml" >&2
      return 1
    fi
    value="${value//"\${$name}"/$version}"
  done
  printf '%s' "$value"
}

header_value() {
  sed -n "s/^$1:[[:space:]]*//Ip" "$headers" | tr -d '\r' | head -1
}

checked=0
failed=0
throttled=0
while IFS=$'\t' read -r expected method path || [ -n "$expected" ]; do
  case "$expected" in
    '' | '#'*) continue ;;
  esac
  path=$(resolve_versions "$path") || exit 2
  args=(-sS -o /dev/null -D "$headers" -w '%{http_code}' --max-time 30 --path-as-is)
  case "$method" in
    GET) ;;
    HEAD) args+=(--head) ;;
    PUT) args+=(-X PUT -H 'Content-Type: application/octet-stream' --data 'anonymous-check') ;;
    POST-JSON) args+=(-H 'Content-Type: application/json' --data '{}') ;;
    POST-FORM)
      args+=(--data 'grant_type=anonymous-check&token=anonymous-check&j_username=anonymous-check&j_password=anonymous-check')
      ;;
    *)
      echo "[anonymous-paths] unknown method '$method' for $path" >&2
      exit 2
      ;;
  esac
  : >"$headers"
  actual=$(curl "${args[@]}" "$base_url$path") || actual="no response"
  checked=$((checked + 1))
  if [ "$actual" != "$expected" ]; then
    failed=$((failed + 1))
    detail=""
    retry_after=$(header_value Retry-After)
    location=$(header_value Location)
    [ -z "$retry_after" ] || detail+=" Retry-After=$retry_after"
    [ -z "$location" ] || detail+=" Location=${location%%\?*}"
    [ "$actual" != "429" ] || throttled=$((throttled + 1))
    printf '[anonymous-paths] FAILED %s %s: expected %s, got %s%s\n' \
      "$method" "$path" "$expected" "$actual" "$detail" >&2
  fi
done <"$list"

if [ "$checked" -eq 0 ]; then
  echo "[anonymous-paths] the list $list has no requests" >&2
  exit 2
fi
if [ "$throttled" -gt 0 ]; then
  echo "[anonymous-paths] $throttled answers were rate limited: raise the limit of that surface for this stack" >&2
fi
printf '[anonymous-paths] %s requests, %s unexpected\n' "$checked" "$failed"
[ "$failed" -eq 0 ]
