---
title: Logs and troubleshooting
description: The format, the fields, the events and the levels of the server log, and how to follow a request.
---

The server writes its log to the output of the container, one event per line, as JSON. Read it with `docker compose -f deploy/compose.yaml logs ahem`, or let any collector that reads container logs pick it up. In development mode the same events are plain text.

## Format

An event looks like this (shown wrapped):

```json
{"timestamp":"2026-12-22T20:20:59.581390998-03:00","sequence":3481,"loggerName":"ahem.access","level":"INFO",
 "message":"request completed","threadName":"quarkus-virtual-thread-0",
 "mdc":{"event":"request.completed","requestId":"6d4c012d-cab7-4f2c-8209-5c3c37954a9a","method":"GET",
  "path":"/api/v1/info","status":"200","durationMs":"104","clientAddress":"203.0.113.9",
  "userId":"969233e4-df27-4f38-bcaf-5df5cf950b9c","credential":"api-key:00000000-0000-0000-0000-000000000001"},
 "hostName":"4f1c2a9b7d10"}
```

The message of an event is always the same text. Everything that varies is a field of `mdc`, always as a string, and a field without a value is left out. An exception is in the `exception` object of its line.

To read the log in a terminal, set `QUARKUS_LOG_CONSOLE_JSON_ENABLED=false` in `deploy/.env`. The fields are then between braces, before the message.

## Levels

| Level | Meaning | What to do |
| --- | --- | --- |
| `ERROR` | Something failed for good, or Ahem has a bug. | Look at it. |
| `WARN` | Something did not work and is retried, or needs you. | Look at it when it repeats. |
| `INFO` | Something happened that you may want to find later. | Nothing. |
| `DEBUG` | Detail for an investigation. Off by default. | Turn it on for a while. |

Turn on the detail of Ahem's own code with `QUARKUS_LOG_CATEGORY__DEV_OMATHEUSMESMO_AHEM__LEVEL=DEBUG`. Do not set `DEBUG` for everything (`QUARKUS_LOG_LEVEL`): the libraries then write request addresses and headers of their own.

## Requests

Every HTTP request has an id. It is in the `X-Request-Id` response header, in the `errorId` of a [problem response](/docs/reference/problems/) or an error page, and in the `requestId` field of the log lines the request causes. Search for it first when something went wrong:

```bash
docker compose -f deploy/compose.yaml logs --no-log-prefix ahem | grep 6d4c012d-cab7-4f2c-8209-5c3c37954a9a
```

The server makes the id up, unless the request comes from a [trusted proxy](/docs/self-hosting/public-access/) that sends one in the header named by `AHEM_LOGGING_REQUEST_ID_HEADER` (letters, digits, dots, dashes and underscores, at most 64). The log of the proxy and the log of Ahem then share the id. Configure the proxy to replace that header, not to pass on what the client sent. With the Cloudflare Tunnel overlay the header is `Cf-Ray`.

The remote MCP server (`ahem-mcp`) writes the same `request.problem` event when it refuses a call without a key, with the `errorId` of its answer as `requestId`. An error that comes from the Ahem server keeps the `errorId` of the server, so search the log of the server for it.

| Event | Category | Level | Fields |
| --- | --- | --- | --- |
| `request.completed` | `ahem.access` | `INFO`, `WARN` for a status of 500 or more, `DEBUG` for static files | `method`, `path`, `status`, `durationMs`, `clientAddress`, `userId`, `credential`, `aborted` when the client went away |
| `request.problem` | `dev.omatheusmesmo.ahem.problem` | `INFO` for a refused request, `ERROR` for a 500, `WARN` for the other server errors | `status`, `problemType`, `path`, `reason`, `violations` with each invalid field and what is wrong with it |

`credential` is `web-session`, or the id of the API key (`api-key:...`) or of the OAuth grant (`grant:...`), never the secret. The path has no query, and the token of a public media link is masked. The access log of Quarkus (`quarkus.http.access-log.*`) does neither: leave it off.

Audit events have their own category, `ahem.audit`. See [Security alerts and audit log](/docs/self-hosting/security-alerts/).

## What is never logged

Keys, tokens, passwords, codes, request and response bodies, and the query of an address. As a last check, text that looks like a credential is replaced by `[redacted]` before a line is written, exception messages included.

The log does hold user ids, client addresses and the user names of audit events. Treat it as personal data when you send it elsewhere.

## Disk space

`deploy/compose.yaml` keeps at most five files of 10 MB per container. Older lines are deleted. Send the log to another machine if you need it for longer.
