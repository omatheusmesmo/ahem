#!/usr/bin/env bash
set -euo pipefail

REPO="${AHEM_REPO:-omatheusmesmo/ahem}"
VERSION="${1:-${AHEM_VERSION:-latest}}"
INSTALL_DIR="${INSTALL_DIR:-${HOME}/.local/bin}"

os=$(uname -s | tr '[:upper:]' '[:lower:]')
if [ "$os" != "linux" ]; then
  echo "Unsupported OS: ${os}. Currently supported: linux." >&2
  exit 1
fi

machine=$(uname -m)
case "$machine" in
  x86_64|amd64) arch="amd64" ;;
  aarch64|arm64) arch="arm64" ;;
  *)
    echo "Unsupported architecture: ${machine}. Currently supported: amd64, arm64." >&2
    exit 1
    ;;
esac

if [ "$VERSION" = "dev" ]; then
  archive=$(curl -fsSL "https://api.github.com/repos/${REPO}/releases/tags/dev" | python3 -I -c '
import json, re, sys
pattern = re.compile(r"ahem-cli-dev-[0-9a-f]+-linux-" + sys.argv[1] + r"\.tar\.gz")
print(next(a["name"] for a in json.load(sys.stdin)["assets"] if pattern.fullmatch(a["name"])))
' "$arch")
  base_url="https://github.com/${REPO}/releases/download/dev"
elif [ "$VERSION" = "latest" ]; then
  VERSION=$(curl -fsSL "https://api.github.com/repos/${REPO}/releases/latest" | python3 -I -c '
import json, sys
tag = json.load(sys.stdin)["tag_name"]
print(tag.lstrip("v"))
')
else
  VERSION="${VERSION#v}"
fi

if [ "$VERSION" != "dev" ]; then
  archive="ahem-cli-${VERSION}-${os}-${arch}.tar.gz"
  base_url="https://github.com/${REPO}/releases/download/v${VERSION}"
fi

tmpdir=$(mktemp -d)
cleanup() {
  rm -rf "$tmpdir"
}
trap cleanup EXIT

echo "Downloading ${archive}..."
curl -fsSL "${base_url}/${archive}" -o "${tmpdir}/${archive}"
curl -fsSL "${base_url}/${archive}.sha256" -o "${tmpdir}/${archive}.sha256"

echo "Verifying SHA-256 checksum..."
if command -v sha256sum > /dev/null 2>&1; then
  (cd "$tmpdir" && sha256sum -c "${archive}.sha256")
elif command -v shasum > /dev/null 2>&1; then
  (cd "$tmpdir" && shasum -a 256 -c "${archive}.sha256")
else
  echo "Neither sha256sum nor shasum is available to verify the checksum." >&2
  exit 1
fi

tar -C "$tmpdir" -xzf "${tmpdir}/${archive}" ahem
mkdir -p "$INSTALL_DIR"
install -m 0755 "${tmpdir}/ahem" "${INSTALL_DIR}/ahem"

echo "Installed ahem to ${INSTALL_DIR}/ahem"
"${INSTALL_DIR}/ahem" version --verbose
