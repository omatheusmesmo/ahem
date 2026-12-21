#!/bin/sh
# Delegates to the canonical POSIX footprint benchmark script at scripts/footprint.sh.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
repo_root=$(CDPATH='' cd -- "$script_dir/../.." && pwd)

if [ "${FOOTPRINT_LIB_ONLY:-0}" = "1" ]; then
  . "$repo_root/scripts/footprint.sh"
  return 0 2>/dev/null || exit 0
fi

exec "$repo_root/scripts/footprint.sh" "$@"
