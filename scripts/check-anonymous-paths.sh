#!/usr/bin/env bash
# Requests every path of a list without credentials and compares the status with the expected one.
# Usage: scripts/check-anonymous-paths.sh BASE_URL [LIST]
set -euo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
base_url="${1:?usage: check-anonymous-paths.sh BASE_URL [LIST]}"
list="${2:-$repo_root/e2e/anonymous-paths.tsv}"

checked=0
failed=0
while IFS=$'\t' read -r expected method path || [ -n "$expected" ]; do
  case "$expected" in
    '' | '#'*) continue ;;
  esac
  args=(-sS -o /dev/null -w '%{http_code}' --max-time 30 --path-as-is)
  case "$method" in
    GET) ;;
    HEAD) args+=(--head) ;;
    POST-JSON) args+=(-H 'Content-Type: application/json' --data '{}') ;;
    POST-FORM)
      args+=(--data 'grant_type=anonymous-check&token=anonymous-check&j_username=anonymous-check&j_password=anonymous-check')
      ;;
    *)
      echo "[anonymous-paths] unknown method '$method' for $path" >&2
      exit 2
      ;;
  esac
  actual=$(curl "${args[@]}" "$base_url$path") || actual="no response"
  checked=$((checked + 1))
  if [ "$actual" != "$expected" ]; then
    failed=$((failed + 1))
    printf '[anonymous-paths] FAILED %s %s: expected %s, got %s\n' "$method" "$path" "$expected" "$actual" >&2
  fi
done <"$list"

if [ "$checked" -eq 0 ]; then
  echo "[anonymous-paths] the list $list has no requests" >&2
  exit 2
fi
printf '[anonymous-paths] %s requests, %s unexpected\n' "$checked" "$failed"
[ "$failed" -eq 0 ]
