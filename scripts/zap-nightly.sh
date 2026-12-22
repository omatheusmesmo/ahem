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
# The anonymous path check asks for more protected paths from one address than the production limit of
# unauthorized answers allows, and must see the status of each path, not 429. Only this stack is relaxed.
export AHEM_SECURITY_RATE_LIMIT_API_401_PER_MINUTE=1000
export AHEM_SECURITY_RATE_LIMIT_API_401_INSTANCE_PER_MINUTE=1000
exec "$repo_root/scripts/e2e-native.sh"
