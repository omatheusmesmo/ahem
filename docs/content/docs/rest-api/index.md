---
title: REST API
description: Where the OpenAPI document is, how to authenticate and what errors look like.
---

The server serves a REST API under `/api/v1`, on the same address as the web UI. The [CLI](/docs/cli/) and
the [MCP server](/docs/mcp/) use it too.

## TL;DR

- This page is for scripts and programs that call the server under `/api/v1`.
- Get the description of every operation at `/q/openapi`, with an API key.
- Start with [Authentication](#authentication) and [One complete request](#one-complete-request).

## OpenAPI document

The server describes every operation at `/q/openapi`. It needs an API key, like the API itself:

```shell
curl -H "Authorization: Bearer $AHEM_KEY" \
  -H "Accept: application/json" \
  "$AHEM_URL/q/openapi"
```

`AHEM_URL` is the address of your server, for example `http://localhost:8080`. The `Accept` header asks
for the document as JSON.

## Authentication

Send an API key in the header `Authorization: Bearer ahm_...`. The web UI session does not work here.

The first key is the one you set as `AHEM_BOOTSTRAP_API_KEY`. It has the admin role: use it to create
other keys, then revoke it. [Self-hosting](/docs/self-hosting/#step-4-create-api-keys-and-retire-the-bootstrap-key)
shows how.

A key has one of the roles `reader`, `editor`, `approver` or `admin`, and each includes the ones before
it. Give scripts and agents an `editor` key, so that approving stays with you.

Some sensitive calls also need a current authenticator code in the header `X-Ahem-Totp` when the owner
of the key has a second factor. See [Second factor and step-up](/docs/self-hosting/#second-factor-and-step-up).

## One complete request

Create a series. This needs an `editor` key:

```shell
curl -i -X POST "$AHEM_URL/api/v1/series" \
  -H "Authorization: Bearer $AHEM_KEY" \
  -H "Content-Type: application/json" \
  -d '{"slug": "experiment-1", "title": "Experiment 1", "timezone": "America/Sao_Paulo"}'
```

The answer is `201 Created` with the series:

```json
{
  "id": "<uuid>",
  "slug": "experiment-1",
  "title": "Experiment 1",
  "timezone": "America/Sao_Paulo",
  "quietWeekdays": []
}
```

The slug takes lowercase letters, digits and hyphens. Sending the same request again answers `409`.

## Quiet weekdays

A series can name the weekdays on which nothing of it is published. See
[Calendar rules](/docs/calendar-rules/#keep-a-weekday-free).

1. To set them at creation, add `"quietWeekdays": ["SUNDAY"]` to the body above. The answer always carries
   `quietWeekdays`, an empty list when there are none.
2. To change them, send the whole new list with an `editor` key:

   ```shell
   curl -i -X PATCH "$AHEM_URL/api/v1/series/experiment-1" \
     -H "Authorization: Bearer $AHEM_KEY" \
     -H "Content-Type: application/json" \
     -d '{"quietWeekdays": ["SATURDAY", "SUNDAY"]}'
   ```

3. To remove them, send `"quietWeekdays": []`.

A name other than `MONDAY` to `SUNDAY`, in capitals, answers `400`.

## Move a whole series

`POST /api/v1/series/{slug}/shift` needs an `editor` key and follows the
[rules of a shift](/docs/calendar-rules/#move-a-whole-series).

```shell
curl -X POST "$AHEM_URL/api/v1/series/experiment-1/shift" \
  -H "Authorization: Bearer $AHEM_API_KEY" -H "Content-Type: application/json" \
  -d '{"from":"2027-01-11","byDays":2}'
```

The answer is the plan: `publications` with old and new times and statuses, `skipped`, `needsApproval`, `findings`,
`blocked` and `confirmationHash`. Nothing changes until you send the same body with `"apply": true` and that
`confirmationHash`. `"keepApproved": true` needs the `approver` role, and YouTube publications it keeps approved fall
under the upload notice of ADR 0002. A plan that changed answers `409`, and so does a plan with an `ERROR` finding.

## Review many publications

`GET /api/v1/publications` lists publications, newest first, with the filters `status`, `network`,
`accountId`, `series`, `from` and `to`, and pages with `cursor` and `size` (at most 100). The items carry
their text and media but not their publishing steps. With `view=review` every item is exactly what
`GET /api/v1/publications/{id}` answers, steps included, and `size` is at most 20: a larger one answers
`400`. Approval stays one request per publication or a bulk request with each reviewed `version`.

## Media, tasks, agenda and metrics

These are the endpoints behind the CLI and the web UI. The OpenAPI document has the full list.

| Call | What it does |
| --- | --- |
| `POST /api/v1/media` | Upload a file (multipart). The same content of one user is stored once. |
| `GET /api/v1/media?sha256=` | Find a file by its hash. |
| `GET /api/v1/media/{id}/content` | The bytes. One satisfiable `Range` gets a `206`, anything else the whole file. |
| `POST /api/v1/media/{id}/variants/jpeg` | Prepare the JPEG that Instagram needs. |
| `DELETE /api/v1/media/{id}` | Remove an unused file. |
| `GET /api/v1/tasks` | Manual follow-up steps and publications that need attention. |
| `POST /api/v1/tasks/{id}/complete`, `.../dismiss` | Close a task. |
| `GET /api/v1/series/{slug}/agenda?lang=pt` | The agenda of a series (`pt` or `en`), as JSON, or as Markdown with `Accept: text/markdown`. |
| `GET /api/v1/publications/{id}/metrics` | The numbers of one publication. `POST .../collect` asks the network again, `PUT .../manual` stores numbers you type. |
| `GET /api/v1/series/{slug}/metrics`, `.../metrics.csv` | The numbers of a series. |
| `GET /api/v1/series/{slug}/metrics/compare?by=linkedin_format` | Compare by `linkedin_format`, `network` or `format`. |

Numbers per 1,000 (such as `saves_per_1000`) are computed by Ahem, not reported by a network.

## Problem responses

An error is a `application/problem+json` document (RFC 9457) with `type`, `title`, `status` and
`instance`, and often `detail`. A request with invalid fields also lists them in `violations`.

| Status | Meaning |
| --- | --- |
| `400` | The request is not valid. |
| `401` | No key, or a key that does not work. |
| `403` | The role is too low, or a code in `X-Ahem-Totp` is needed. |
| `404` | It does not exist, or it belongs to someone else. |
| `409` | It clashes with the current state: a duplicate, a status that does not allow the action, a calendar rule or a lock down. |
| `412` | The `If-Match` version is old. Read again and retry. |
| `413` | The body is too large. |
| `415` | The media type is not supported. |
| `422` | The content breaks a rule, for example a format limit. |
| `429` | Too many requests. Wait for the time in `Retry-After`. |
| `502` | A network refused or failed during the account connection or another call. |
| `503` | Something the server needs is not available for now. Try again later. |

## Approving what you saw

Approval is bound to the `version` of the publication that the person was shown, so that a change made in
between is never approved unseen.

| Request | Where the version goes |
| --- | --- |
| `POST /api/v1/publications/{id}/approve` | `?version=3` |
| `POST /api/v1/publications/{id}/publish-now` | `?version=3` |
| `POST /api/v1/publications/{id}/schedule` with `"approve": true` | `"version": 3` in the body |
| `POST /api/v1/publications/approve` | `"reviewed": [{"id": "...", "version": 3}]` in the body |

The version is required: without it the answer is `400`. When it is not the current one, the answer is `409`
with the type `urn:ahem:problem:concurrent-update` and nothing changes: read the publication again, show it
again and ask again. A bulk approval, by `ids` or by `series`, approves only publications that are in
`reviewed` at their current version, and approves none of them when one is not.

`POST /api/v1/publications/{id}/retry` takes no version: it is only accepted for a publication that is
`FAILED` or `NEEDS_ATTENTION`, whose content cannot be edited.

## Schedule and approve

`POST /api/v1/publications/{id}/schedule` only schedules. A caller with the `approver` role can add
`"approve": true` to approve in the same request:

```json
{"scheduledAt": "2027-01-11T12:00:00Z", "approve": true, "version": 3}
```

It is the same approval as `POST /api/v1/publications/{id}/approve`, with the same audit record. If a
calendar rule reports an error, the answer is `409` and nothing is scheduled; `"force": true` overrides it,
and is only accepted together with `approve`. Another role gets `403` and nothing changes. For YouTube,
approving certifies the upload notice of the YouTube Terms of Service, as the web UI shows it.

The same request moves a publication that is already `APPROVED` to the new time, and it stays approved. A
refusal leaves it approved at its old time. Without `"approve": true` the answer is `422`.

To change a publication with `PATCH`, send the version from the `ETag` header back in `If-Match`.

Uploading media and importing kits from another machine are easier with the [CLI](/docs/cli/).
