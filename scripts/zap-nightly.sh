#!/usr/bin/env bash
# Starts the native end-to-end stack with a web admin user, runs the scenario so that the pages have
# data, then runs scripts/zap-stack-checks.sh against it. Needs what scripts/e2e-native.sh needs,
# plus jq and ZAP_IMAGE.
set -euo pipefail

repo_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
: "${ZAP_IMAGE:?set ZAP_IMAGE to the pinned ZAP image}"

cli_bin="${AHEM_CLI_BIN:-$(ls "$repo_root"/ahem-cli/target/*-runner | head -1)}"
admin_pass=$(sed -n 's/^admin_pass="\([^"]*\)"$/\1/p' "$repo_root/scripts/e2e-native.sh")
if [ -z "$admin_pass" ]; then
  echo "[zap] cannot read admin_pass from scripts/e2e-native.sh" >&2
  exit 1
fi

AHEM_E2E_ADMIN_HASH=$(printf '%s\n' "$admin_pass" | "$cli_bin" admin hash-password --stdin)
export AHEM_E2E_ADMIN_HASH
export AHEM_E2E_HOOK="$repo_root/scripts/zap-stack-checks.sh"
exec "$repo_root/scripts/e2e-native.sh"
