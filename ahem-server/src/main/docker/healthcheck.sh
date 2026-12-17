#!/usr/bin/bash
# Readiness probe for the container HEALTHCHECK. The micro runtime image ships bash but neither curl
# nor wget, so the request is written to a TCP socket opened by bash itself.
exec 3<>"/dev/tcp/127.0.0.1/${QUARKUS_HTTP_PORT:-8080}" || exit 1
printf 'GET /q/health/ready HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
read -r _ status _ <&3
[ "$status" = "200" ]
