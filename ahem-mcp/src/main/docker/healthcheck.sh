#!/usr/bin/bash
# Readiness probe for the container HEALTHCHECK. The MCP server has no management interface, so it reads
# the HTTP port. The micro runtime image ships bash but neither curl nor wget, so the request is written
# to a TCP socket opened by bash itself.
port="${AHEM_MCP_HTTP_PORT:-8081}"
exec 3<>"/dev/tcp/127.0.0.1/${port}" || {
  echo "healthcheck: cannot connect to the MCP server on port ${port}" >&2
  exit 1
}
printf 'GET /q/health/ready HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
read -r _ status _ <&3
if [[ "$status" != "200" ]]; then
  echo "healthcheck: readiness on port ${port} answered '${status:-no status}' instead of 200" >&2
  exit 1
fi
