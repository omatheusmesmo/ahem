---
title: Logs and troubleshooting
description: The format, the fields, the events and the levels of the server log, how to follow a request, and optional tracing.
---

The server writes its log to the output of the container, one event per line, as JSON. Read it with `docker compose -f deploy/compose.yaml logs ahem`, or let any collector that reads container logs pick it up. In development mode the same events are plain text.

## TL;DR

1. Read the log: `docker compose -f deploy/compose.yaml logs ahem`.
2. To find one failed request, search for its `requestId` (the `errorId` of the error).
3. To see what happened to a publication, [follow its `publicationId`](#follow-one-publication).
4. For more detail, set `QUARKUS_LOG_CATEGORY__DEV_OMATHEUSMESMO_AHEM__LEVEL=DEBUG` for a while.
5. Optional: set `AHEM_TRACING_ENABLED=true` and `AHEM_TRACING_ENDPOINT` to send [traces](#traces).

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

`ahem-mcp` also writes one `outbound.completed` event in the category `ahem.outbound` for every answer it gets from the Ahem server, `WARN` for a status of 400 or more, with `method`, `path` without the query, `status`, `durationMs` and `requestId`. The `requestId` of this line is the one the server made for the call, so search the log of the server for it, also when the tool call succeeded. One tool call can make several calls and has one line for each. With tracing on the lines also have `traceId`. A call that gets no answer has no line.

```bash
docker compose -f deploy/compose.yaml --profile mcp logs --no-log-prefix ahem-mcp | grep outbound.completed
```

| Event | Category | Level | Fields |
| --- | --- | --- | --- |
| `request.completed` | `ahem.access` | `INFO`, `WARN` for a status of 500 or more, `DEBUG` for static files | `method`, `path`, `status`, `durationMs`, `clientAddress`, `userId`, `credential`, `aborted` when the client went away |
| `request.problem` | `dev.omatheusmesmo.ahem.problem` | `INFO` for a refused request, `ERROR` for a 500, `WARN` for the other server errors | `status`, `problemType`, `path`, `reason`, `violations` with each invalid field and what is wrong with it |

`credential` is `web-session`, or the id of the API key (`api-key:...`) or of the OAuth grant (`grant:...`), never the secret. The path has no query, and the token of a public media link is masked. The access log of Quarkus (`quarkus.http.access-log.*`) does neither: leave it off.

Audit events have their own category, `ahem.audit`. See [Security alerts and audit log](/docs/self-hosting/security-alerts/).

## Publications

A scheduler run looks for due publications every few seconds and works on the ones it claims. All lines of one run have the same `runId`, and all lines about one publication have its `publicationId`. The lines of a step also have `accountId`, `network`, `step`, `stepPosition` and `attempt`.

| Event | Level | Meaning and fields |
| --- | --- | --- |
| `publication.claimed` | `INFO` | A run took the publication. `workerId`, `runId`. |
| `publication.step` | `INFO`, `WARN`, `ERROR` | A step ended. `outcome`, `durationMs`, and `nextAttemptAt` and `reason` where they apply. |
| `publication.status` | `INFO`, `WARN` for `NEEDS_ATTENTION`, `ERROR` for `FAILED` | The [state](/docs/publication-states/) changed, by a run or by a person. `fromStatus` (absent for a new publication), `toStatus`, `reason`. |
| `publication.step_exception` | `WARN` | A step failed in an unexpected way. Has the `exception`. |
| `publication.run_failed` | `WARN`, `ERROR` | The run of a publication stopped. Has the `exception`. |
| `publication.released` | `INFO` | The server is stopping and leaves the publication for the next start. |
| `circuit_breaker.changed` | `WARN`, `INFO` when it closes | Calls of one user to a network are paused, tried again or back to normal. `ownerId`, `network`, `state`. |
| `publication.step_started`, `scheduler.poll` | `DEBUG` | A step begins. A run looked for work, `claimed` says how much it found. |

The outcomes of a step:

| `outcome` | Level | Meaning |
| --- | --- | --- |
| `DONE` | `INFO` | Finished. |
| `WAITING` | `INFO` | The network is still processing. Ahem asks again at `nextAttemptAt`. |
| `RETRYABLE` | `WARN` | It failed and is tried again at `nextAttemptAt`. |
| `NEEDS_ATTENTION` | `WARN` | You have to do something first. |
| `FAILED` | `ERROR` | It failed for good. |

Lifting a lockdown can move many publications back to `SCHEDULED` in one statement. That has one audit event with the number, and no `publication.status` line for each.

## Calls to the networks

Every answer from a network and from the keys address of an identity-aware proxy is one `outbound.completed` event in the category `ahem.outbound`: `INFO`, or `WARN` for a status of 400 or more. Its fields are `method`, `host`, `path`, `status`, `durationMs`, and where the answer has them `rateLimit` (the rate limit headers) and `providerRequestId` (the id to give to the support of the network). It also has the fields of the step or the request that made the call.

`path` is a template such as `/2/users/{userId}/tweets`. It is `{url}` when the network gave the whole address, because such an address can be a secret in itself. Calls to a notify webhook have no such line, since the address often is the secret: only a failed delivery is logged, with its status and without the address.

A call that gets no answer, because the connection failed or timed out, has no line of its own. The `reason` of the `publication.step` event says so.

## Accounts, vault and jobs

The lines about a publication step or status, an account or a circuit breaker have `ownerId`: the user the publication or the account belongs to. `userId` is the user who sent the request, so a scheduled run has none.

| Event | Level | Fields |
| --- | --- | --- |
| `account.connect_started`, `account.connected`, `account.refreshed`, `account.disconnected` | `INFO` | `network`, and `accountId` once there is one |
| `account.connect_failed`, `account.refresh_failed`, `account.revoke_failed` | `WARN` | `network`, `accountId`, `reason`. A refresh that failed for a passing reason also has `nextAttemptAt`. |
| `account.long_posts_check_failed` | `WARN` | `accountId`, `reason`. The stored long post permission is kept. |
| `account.refresh_incomplete` | `WARN` | `network`, `accountId`, `reason`. The scheduled refresh stopped with an error and is tried at the next run, unless the account needs a new connection. When a refresh failed, for a refusal or for a passing reason, `account.refresh_failed` comes just before it. |
| `account.needs_reauth` | `WARN` | `network`, `accountId`. Connect the account again. |
| `vault.stored`, `vault.deleted` | `INFO` | `accountId`, `credentialKind` |
| `vault.read` | `DEBUG` | `accountId`, `credentialKind` |
| `vault.rotated`, `vault.migrated` | `INFO` | `keyProvider`, `keyVersion`, `credentials` |
| `vault.unavailable` | `WARN` | `keyProvider`, `accountId`, `credentialKind` |
| `vault.decrypt_failed` | `ERROR` | `keyProvider`, `keyVersion`, `accountId`, `credentialKind`. The key of that version is wrong or missing. |
| `media.uploaded` | `INFO` | A file arrived through an upload URL. `mediaId`, `clientAddress`. |
| `media.upload_spool_left` | `WARN` | The temporary file of such an upload could not be deleted. `reason`. |
| `passkey.refused` | `INFO` | `reason`. A passkey answer was refused. |
| `metrics.collected` | `INFO` | `publicationId`, `checkpointHours`, `outcome` |
| `metrics.retry` | `WARN` | `publicationId`, `checkpointHours`, `attempt`, `nextAttemptAt`, `reason` |

Every scheduled job sets `job` and `runId` on its lines: `publishing`, `token-refresh`, `metrics`, `metrics-reconfirmation`, `retention` and `storage-watch`.

## Follow one publication

You need the id of the publication. It is in the address of its page in the web UI, and `ahem` and the REST API show it. Then ask for its lines, here with `jq`:

```bash
docker compose -f deploy/compose.yaml logs --no-log-prefix ahem \
  | jq -Rr 'fromjson? | select(.mdc.publicationId == "5297bd65-a249-4f62-8961-85757dfb78da")
      | [.timestamp, .level, .mdc.event, .mdc.step, .mdc.outcome // .mdc.toStatus // .mdc.status, .mdc.reason]
      | @tsv'
```

Read the answer from the top:

1. `publication.status` with `toStatus` `APPROVED`: somebody approved it. The `requestId` leads to the request and its `userId`. Without this line it was not approved.
2. `publication.claimed`: the scheduler took it. If the scheduled time has passed and this line is missing, look for a [lock down](/docs/self-hosting/compromised/), and set `QUARKUS_LOG_CATEGORY__DEV_OMATHEUSMESMO_AHEM__LEVEL=DEBUG` to see `scheduler.poll`.
3. `outbound.completed`: what the network answered, with the status and the rate limits.
4. `publication.step`: how each step ended. `RETRYABLE` has a `reason` and a `nextAttemptAt`. Nothing happens before that time.
5. `publication.status` with `PUBLISHED`, `FAILED` or `NEEDS_ATTENTION`: the end, with the `reason`.

A `reason` that comes from a network is cut: addresses, long codes and anything that looks like a response body are left out, so it can read `[body left out]`. The page of the publication has a longer text: the error message and code of the network, at most 1000 characters, with tokens and long codes masked. The body of the answer is not kept as a reason. The `status` of the last `outbound.completed` says the rest.

If that is not enough, search for the `runId` of the failed step. It also finds the lines that are not about one publication, such as `account.refresh_failed` or `vault.unavailable`.

| What you see | Usual cause |
| --- | --- |
| `RETRYABLE` with status 429 in `outbound.completed` | The rate limit of the network. Ahem waits as long as the network asks. |
| `account.needs_reauth` | The network no longer accepts the tokens. Connect the account again. |
| `circuit_breaker.changed` with `OPEN` | Many calls to that network failed. Ahem pauses and tries again. |
| `vault.decrypt_failed` | The vault key of that version was changed or removed. |
| Nothing after `publication.claimed` | The server stopped in the middle. The next start continues at the same step. |

## Traces

The server and the MCP server can send traces to an [OpenTelemetry](https://opentelemetry.io/) collector of your own. It is off by default: nothing is sent, no connection is opened and the log looks as described above. Ahem ships no collector, and `deploy/compose.yaml` adds none.

Turn it on in `deploy/.env` and restart. The same image serves both cases.

```bash
AHEM_TRACING_ENABLED=true
AHEM_TRACING_ENDPOINT=http://collector:4318
```

The collector has to be reachable from the containers. See the [configuration](/docs/configuration/#tracing) for the protocol, the headers of a collector that wants a token and the share that is traced.

What you get:

| Span | What it is |
| --- | --- |
| One per HTTP request of the server | Named with the method and the route template, such as `GET /public/media/{token}/{filename}`. Health checks and static files have none. |
| One per call to another service | Named with the method and, where the client has one, the path template. |
| `publication.step <action>`, one per publishing step | With the ids of the publication and the account, the network, the step, its position, the attempt and the outcome. |
| One per HTTP request of `ahem-mcp`, and one per call it makes | The call to the server carries a `traceparent` header, so both are one trace. |

Log lines written inside a span have `traceId`, `spanId` and `sampled` in `mdc` (and `parentId` where there is a parent), next to `requestId` and `runId`. The access line, written after the span of its request ended, has `traceId` and `spanId`. `X-Request-Id` and `requestId` stay as they were: they are not the trace id.

The server takes a `traceparent` header from whoever calls it, and sends none to anyone: the networks and your webhook learn nothing about your traces. A caller can therefore choose the trace id of its request and mark it as not to be traced. Do not treat a trace id as proof of anything. `tracestate` and `baggage` headers are not read.

### What a span holds

Only these attributes leave Ahem. Everything else an instrumentation records is dropped before export, including what a later version adds.

- `http.request.method`, `http.response.status_code`, `http.route`, `http.request.body.size`, `http.response.body.size`, `url.scheme`, `network.protocol.version`, `error.type`
- `server.address` and `server.port` of a call to another service, only when the host is one of the configured network addresses
- the `ahem.*` attributes of a publishing step
- of an exception, its class name

So a span has no address path or query (public media tokens, OAuth `code` and `state`, access tokens), no header, no body, no client address, no user agent, no user id, no exception message or stack trace, and no address of a webhook or a signed upload. The collector still learns which routes are called, when, how often, how long they take and which publications are published. It also gets the name of the service, its version and the container host name.

Metrics and logs are not sent. Database statements are not traced. The command line tool is not traced.

### Cost

The tracing libraries are part of the image whether you use them or not. While tracing is off no span is made and no exporter runs. While it is on, spans are sent in batches from a bounded queue, apart from the requests: a request does not wait for the collector, and spans that cannot be delivered are lost.

## What is never logged

Keys, tokens, passwords, codes, request and response bodies, and the query of an address. As a last check, text that looks like a credential is replaced by `[redacted]` before a line is written, exception messages included.

The log does hold user ids, client addresses and the user names of audit events. Treat it as personal data when you send it elsewhere.

## Disk space

`deploy/compose.yaml` keeps at most five files of 10 MB per container. Older lines are deleted. Send the log to another machine if you need it for longer.
