#!/usr/bin/bash
# Readiness probe for the container HEALTHCHECK. It reads the management interface, which listens on
# loopback inside the container and is never published. The micro runtime image ships bash but neither
# curl nor wget, so the request is written to a TCP socket opened by bash itself.
host="${QUARKUS_MANAGEMENT_HOST:-127.0.0.1}"
port="${QUARKUS_MANAGEMENT_PORT:-9000}"
exec 3<>"/dev/tcp/${host}/${port}" || {
  echo "healthcheck: cannot connect to the management interface at ${host}:${port}" >&2
  exit 1
}
printf 'GET /q/health/ready HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
read -r _ status _ <&3
if [[ "$status" != "200" ]]; then
  echo "healthcheck: readiness at ${host}:${port} answered '${status:-no status}' instead of 200" >&2
  exit 1
fi
