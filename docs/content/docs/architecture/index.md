---
title: Architecture
description: How Ahem is put together.
---

Ahem is one core with several ways in. `ahem-server` holds the data and does the publishing. It serves the REST API and the web UI. The `ahem` CLI and the `ahem-mcp` server are clients of the REST API: they run as separate processes and authenticate with a bearer token, such as an API key.

## Modules

| Module | Contents |
| --- | --- |
| `ahem-server` | The Quarkus application: REST API, web UI, scheduler, network adapters, PostgreSQL |
| `ahem-cli` | The `ahem` command line client |
| `ahem-mcp` | The MCP server for agents |
| `ahem-api` | Request and response records shared by the server and its clients |
| `ahem-client` | Code shared by the clients for servers behind an identity-aware proxy |
| `ahem-kit` | The [kit](/docs/kit-format/) scanner, plain Java |
| `ahem-password` | Password policy and Argon2id hashing, shared by the server and the CLI |
| `ahem-tracing` | Optional OpenTelemetry tracing of the server and the MCP server, and the filter for what a span may carry |
| `ahem-vault-spi` | The port for encryption key providers |
| `ahem-vault-transit` | Optional [Vault Transit](/docs/self-hosting/vault-transit/) key provider, built with `-Pvault-transit` |

## Ports and adapters

The packages of `ahem-server` point inwards:

- `domain`: entities, value objects and business rules, in plain Java.
- `application`: use cases, the ports (interfaces in `application.port`) and configuration.
- `adapter.in.*`: what calls the application, such as `rest`, `web`, `security` and `health`.
- `adapter.out.*`: what the application calls, such as `persistence`, `media`, `notify` and one package for each social network under `network`.

`domain` and `application` never import an adapter, and adapters do not depend on each other.

## Publication life cycle

| From | To |
| --- | --- |
| `DRAFT` | `SCHEDULED`, `CANCELLED` |
| `SCHEDULED` | `APPROVED`, `CANCELLED` |
| `APPROVED` | `SCHEDULED`, `PUBLISHING`, `CANCELLED` |
| `PUBLISHING` | `PUBLISHED`, `FAILED`, `NEEDS_ATTENTION` |
| `FAILED`, `NEEDS_ATTENTION` | `APPROVED` (retry) |

`PUBLISHED` and `CANCELLED` are final. Approval is required by default (`ahem.approval.required`).

## Publishing

A scheduled job claims the publications that are due, with `FOR UPDATE SKIP LOCKED` and a lease, at most one for each account. Each one runs on its own virtual thread.

A publication is a list of persistent steps that the network adapter plans. The steps run one after the other, outside database transactions, and the state is saved before and after each remote call. Each step ends in one of these results:

| Result | Meaning |
| --- | --- |
| `Done` | The step succeeded. It may add further steps |
| `Wait` | The network is still processing: ask again later, without using up an attempt |
| `Retryable` | A transient failure: retry with backoff, up to `ahem.scheduler.max-attempts` |
| `Fatal` | The publication moves to `FAILED` |
| `NeedsAttention` | A person has to act: the publication moves to `NEEDS_ATTENTION` |

## Adding a network

Add the network and its formats to the domain, then implement the ports in a new package under `adapter.out.network`:

- `PublisherPort`: the formats, the plan of steps and the execution of one step.
- `OAuthProviderPort`: authorization, token exchange and refresh.
- `MetricsPort`: collecting metrics.

The implementations are CDI beans found through `@All`. Read [ADR 0002: Platform terms](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md) first: its rules bind every adapter. The code, test and native image rules are in [AGENTS.md](https://github.com/omatheusmesmo/ahem/blob/main/AGENTS.md).
