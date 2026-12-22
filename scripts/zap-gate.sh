#!/usr/bin/env bash
# Fails when a ZAP JSON report holds an alert of medium risk or higher, or of a rule marked FAIL, that
# the rules file does not accept. zap-baseline.py decides by rule id only, never by risk.
# Usage: scripts/zap-gate.sh REPORT_JSON RULES_FILE
set -euo pipefail

report="${1:?usage: zap-gate.sh REPORT_JSON RULES_FILE}"
rules_file="${2:?usage: zap-gate.sh REPORT_JSON RULES_FILE}"

if [ ! -s "$report" ]; then
  echo "[zap-gate] no report at $report" >&2
  exit 2
fi

rules='[]'
previous=""
while IFS= read -r line || [ -n "$line" ]; do
  case "$line" in
    '' | '#'*)
      previous="$line"
      continue
      ;;
  esac
  IFS=$'\t' read -r id action third reason <<<"$line"
  case "$action" in
    IGNORE)
      if [ -z "${reason// /}" ]; then
        echo "[zap-gate] rule $id is ignored without a reason in the fourth column" >&2
        exit 2
      fi
      ;;
    OUTOFSCOPE)
      if [[ "$previous" != '# '?* ]] || [ -z "$third" ]; then
        echo "[zap-gate] rule $id needs a URL regex and a reason in a comment on the line above" >&2
        exit 2
      fi
      ;;
    FAIL | WARN | INFO) ;;
    *)
      echo "[zap-gate] unknown action '$action' for rule $id in $rules_file" >&2
      exit 2
      ;;
  esac
  rules=$(jq -c --arg id "$id" --arg action "$action" --arg value "$third" \
    '. + [{id: $id, action: $action, value: $value}]' <<<"$rules")
  previous="$line"
done <"$rules_file"

if ! jq -e '.site | length > 0' "$report" >/dev/null; then
  echo "[zap-gate] the report lists no site, so it proves nothing" >&2
  exit 2
fi

blocking=$(jq -r --argjson rules "$rules" '
  def has_action($id; $action): any($rules[]; .id == $id and .action == $action);
  def excluded($id; $uri):
    any($rules[]; .action == "OUTOFSCOPE" and (.id == $id or .id == "*") and (.value as $re | $uri | test($re)));
  .site[].alerts[]?
  | .pluginid as $id
  | select((.riskcode | tonumber) >= 2 or has_action($id; "FAIL"))
  | select(has_action($id; "IGNORE") | not)
  | [.instances[]?.uri | select(excluded($id; .) | not)] as $uris
  | select(($uris | length) > 0 or ((.instances | length) == 0))
  | "\($id) \(.riskdesc): \(.name)\n" + ($uris[:5] | map("    " + .) | join("\n"))
' "$report")

if [ -n "$blocking" ]; then
  echo "[zap-gate] alerts that are not accepted in $rules_file:" >&2
  printf '%s\n' "$blocking" >&2
  exit 1
fi
echo "[zap-gate] no unaccepted alert of medium risk or higher"
