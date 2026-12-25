---
title: Problem types
description: Every error the REST API answers, what it means and what to do about it.
---

Every error of the REST API is an `application/problem+json` document (RFC 9457):

```json
{
  "type": "urn:ahem:problem:resource-not-found",
  "title": "Resource not found",
  "status": 404,
  "detail": "There is no publication 3f2c1a9e-0000-4000-8000-000000000000",
  "instance": "/api/v1/publications/3f2c1a9e-0000-4000-8000-000000000000",
  "errorId": "9b1d0c6e-0000-4000-8000-000000000000"
}
```

`type` is stable, so scripts can rely on it. `title` is fixed for a type. `detail` is about this request and its wording can change.

## TL;DR

- This page lists the errors of the REST API, for people and scripts that got one.
- Look up its `type` under [Types of Ahem](#types-of-ahem).
- To see why it happened, [search the log](#find-the-failure-in-the-log) for its `errorId`.

## Find the failure in the log

The `errorId` is the id of the request, the same as in the `X-Request-Id` response header. In the log it is the field `requestId`. The server writes one `request.problem` line that says why the request failed, and the other lines of the request have the id too. A client error is logged at `INFO`, a 500 at `ERROR` and the other server errors at `WARN`, both with the stack trace when there is one.

```sh
docker compose logs ahem | grep 9b1d0c6e-0000-4000-8000-000000000000
```

It is usually a UUID, but behind a trusted proxy it is the id the proxy gave the request, such as `Cf-Ray` of Cloudflare. Treat it as text. [Logs and troubleshooting](/docs/self-hosting/logging/) has the details.

A record that belongs to another user answers exactly like one that does not exist.

In the web UI the same failures are HTML pages with the status, what happened, what to do next and the `errorId`. `/ui/error?code=` accepts only `csrf`, `not-found`, `invalid-input`, `conflict` and `step-up-required`.

## In the command line and in agents

The CLI prints `title`, `detail`, each violation as `field: message` and the `errorId` on standard error, and exits with a non-zero code. A failure it did not expect has the title `Unexpected CLI error`; run the command again with `--verbose` to see the stack trace, with credentials masked. The MCP server puts the same members in the error of the tool. When the answer is not a problem document (a proxy page, an empty body), neither of them passes it on: they give the status and say what to check.

## Types of Ahem

| Type | Status | Title | When it happens | What to do |
|------|--------|-------|-----------------|------------|
| `urn:ahem:problem:calendar-rule-violated` | 409 | Calendar rule violated | The schedule breaks a calendar rule that is set to `ERROR`. | Choose another time, or change the rule. |
| `urn:ahem:problem:composition-refused` | 422 | Composition refused | A composition cannot be applied to every target, or a composition of an imported kit has an error, so nothing was written. | Fix what `findings` and `refused` list, or apply only the valid targets. |
| `urn:ahem:problem:concurrent-update` | 409 | Changed by someone else | The record changed since you read it. | Read it again and repeat the change. |
| `urn:ahem:problem:csrf-token-invalid` | 403 | Form out of date | A web UI form came without the token of the current session. | Reload the page and send the form again. |
| `urn:ahem:problem:duplicate-resource` | 409 | Already exists | Something with that name or key is already there. | Use another value, or change the existing record. |
| `urn:ahem:problem:illegal-status-transition` | 409 | Status change not allowed | The publication cannot move from its status to the one asked for. | Read its status and allowed actions first. |
| `urn:ahem:problem:invalid-request` | 400 | Invalid request | A field breaks a validation rule. | Fix the fields listed in `violations`. |
| `urn:ahem:problem:key-provider-unavailable` | 503 | Key provider unavailable | The vault key provider cannot be reached. | Check the provider, then retry. |
| `urn:ahem:problem:last-instance-admin` | 409 | Last instance admin | The change would leave no active instance administrator. | Make another user an administrator first. |
| `urn:ahem:problem:lockdown-active` | 409 | Lock down in effect | Publishing is locked down. | An administrator lifts the lock down. |
| `urn:ahem:problem:media-in-use` | 409 | Media in use | A publication still uses the file. | Remove it from the publication first. |
| `urn:ahem:problem:media-link-not-found` | 404 | Not Found | A public media link or an upload URL is invalid or has expired. | Nothing: the server says no more on purpose. |
| `urn:ahem:problem:metrics-unavailable` | 503 | Metrics temporarily unavailable | The network did not give its metrics. | Retry later, after `retryAfterSeconds` when present. |
| `urn:ahem:problem:network-not-configured` | 422 | Network not configured | The network is off or has no client credentials. | Set the settings that `detail` names. |
| `urn:ahem:problem:oauth-callback-failed` | 400 | Account connection failed | The return from the network cannot be accepted, or the network refused to say which account signed in. | Read `detail`, then start connecting the account again. |
| `urn:ahem:problem:oauth-provider-error` | 502 | Network sign-in failed | The network refused the request or gave an answer Ahem cannot use. | Read `detail`, check the app of that network, then retry. |
| `urn:ahem:problem:password-check-busy` | 429 | Password check busy | Too many passwords are being checked. | Wait for the time in `Retry-After`. |
| `urn:ahem:problem:precondition-failed` | 412 | Precondition failed | The `If-Match` value is not the current version. | Read the record again and send its `ETag`. |
| `urn:ahem:problem:proxy-assertion-refused` | 403 | Proxy assertion refused | The request did not come through the identity-aware proxy with a valid assertion. | Use the public address of the server. |
| `urn:ahem:problem:proxy-assertion-unavailable` | 503 | Proxy assertion cannot be verified | The signing keys of the proxy cannot be fetched. | Retry later, and check the server log. |
| `urn:ahem:problem:resource-not-found` | 404 | Resource not found | There is no such record for you. | Check the id or slug. |
| `urn:ahem:problem:rule-violated` | 422 | Business rule violated | The request breaks a rule that `detail` states. | Change the request. |
| `urn:ahem:problem:second-factor-required` | 403 | Second factor required | The action needs an enrolled second factor. | Enrol one in the web UI under Security. |
| `urn:ahem:problem:step-up-required` | 403 | Step-up authentication required | The action needs a fresh code from the second factor. | Send it in the `X-Ahem-Totp` header. With [passkey only](/docs/self-hosting/passkeys/#passkey-only) on, do it in the web UI. |
| `urn:ahem:problem:unsupported-media-file` | 415 | Unsupported media file | The uploaded file is not of an accepted format. | Upload a file of an accepted format. |
| `urn:ahem:problem:upload-length-mismatch` | 400 | Upload length mismatch | The `Content-Length` of an upload differs from the size the URL was requested for. | Send that exact file. |
| `urn:ahem:problem:upload-too-large` | 413 | Upload too large | The file is larger than the server accepts, or the body is longer than the size the URL was requested for. | Send a smaller file, or request a URL for the file you send. |
| `urn:ahem:problem:vault-key-missing` | 409 | Vault key missing | A stored credential needs a key version that is not configured. | Configure that version again, then rotate. |

## Plain HTTP errors

These have the type `about:blank`: the status says it all.

| Status | When it happens | What to do |
|--------|-----------------|------------|
| 400 | The request cannot be read. | Check the syntax of the body and the headers. |
| 401 | No valid API key or OAuth access token. | Send one as `Authorization: Bearer <token>`. |
| 403 | The credential may not do this. | Use a credential with a higher role. |
| 404 | There is no such path. | Check the URL against the OpenAPI document at `/q/openapi`. |
| 405 | The path does not accept that method. | Check the method. |
| 413 | The body is too large, or has no `Content-Length`. A chunked media upload over the limit is cut off with an empty body. | Send a smaller body with its length. |
| 415 | The path does not accept that `Content-Type`. | Send the type the path expects. |
| 429 | Too many requests. | Wait for the time in `Retry-After`. |
| 500 | Ahem failed unexpectedly. | Search the log for the `errorId` and report it. |

The token, revocation and registration endpoints under `/oauth/` answer errors in the format of OAuth (RFC 6749), not in this one.
