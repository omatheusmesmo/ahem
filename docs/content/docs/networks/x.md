---
title: X
description: Developer app setup, OAuth 2.0 PKCE, pricing guardrails, and compliance rules for X.
---

Ahem connects to X with OAuth 2.0 Authorization Code flow with PKCE and publishes approved original posts and self-authored threads using the official X API v2 Posts and Media endpoints.

Facts in this guide were verified against the official X documentation on 2026-12-17 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md) and [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md).

## What you need

- An X account and an X Developer account with a project and app.
- Pay-per-use credits loaded in the X Developer Console.
- A callback address configured as `AHEM_PUBLIC_BASE_URL`: `https`, or `http` on the same machine at `127.0.0.1`. Only your browser follows it; whether X accepts a private network name is not tested.

## Create the app step by step

1. Create a developer account, project, and app in the X Developer Console.
2. Enable **OAuth 2.0** user authentication.
3. Choose app type **Web App, Automated App or bot** (a confidential client: Ahem sends the Client ID and Client Secret in an `Authorization: Basic` header to the token endpoint, never in the request body). Do not select Native or SPA.
4. Set **Callback URL** to:

   ```text
   {AHEM_PUBLIC_BASE_URL}/oauth/callback/x
   ```

   X validates the callback URL by exact match. A trailing slash, scheme mismatch, or port mismatch fails authorization.
5. Set **Website URL** (required by the form) to your project or personal site.
6. Keep the **Client ID** and **Client Secret** for [Give Ahem the credentials](#give-ahem-the-credentials). Never commit them.
7. Buy pay-per-use credits and set a spending limit in the Developer Console.

Do not configure OAuth 1.0a. It is disabled for new apps and scheduled to retire on 2027-03-31.

## Scopes

Ahem requests these OAuth 2.0 scopes during authorization (`XOAuthProvider`):

- `tweet.read`
- `tweet.write`
- `users.read`
- `media` (replaces the deprecated alias `media.write`; existing `media.write` tokens continue to work)
- `offline.access` (required so X issues a refresh token)

## Give Ahem the credentials

In the web UI open **Accounts**. The X panel shows the redirect URL to register and takes the client id and the client secret. Saving needs the `approver` role and a fresh second factor, and needs no restart. The secret is stored encrypted and never shown again. Then follow **Continue to X authorization**. The same is available over the API with `PUT /api/v1/me/network-apps/x`.

The form checks only that each value has no spaces or special characters inside. X checks the values themselves when you authorize.

### With environment variables instead

The variables give the server a default app, used by the instance administrator (other users save their own app). A change needs a restart, and the Accounts page says when a network is set up this way. An app saved in the web UI takes precedence for its owner.

```dotenv
AHEM_NETWORKS_X_ENABLED=true
AHEM_NETWORKS_X_CLIENT_ID=<your-client-id>
AHEM_NETWORKS_X_CLIENT_SECRET=<your-client-secret>
```

Optional pricing, budget, and daily cap overrides, set in `deploy/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_NETWORKS_X_PRICE_POST` | `0.015` | Estimated cost (USD) of a post without a URL. |
| `AHEM_NETWORKS_X_PRICE_POST_WITH_URL` | `0.20` | Estimated cost (USD) of a post containing a URL. |
| `AHEM_NETWORKS_X_PRICE_POST_READ` | `0.001` | Estimated cost (USD) per owned post read (resume lookup). |
| `AHEM_NETWORKS_X_MONTHLY_BUDGET` | unset | Optional monthly UTC cap (USD). Blocks new X publishes when projected spend exceeds this limit. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X` | `30` | Conservative per-account daily post cap enforced locally by Ahem. |

## What works without review

Under X's Pay-Per-Use access, no separate enterprise review is required to connect your own account with OAuth 2.0 PKCE once the app is created, provided your written use-case description is accurate and you do not deviate materially from it.

Suggested use-case description (from ADR 0002):

> Ahem is a private, self-hosted publishing tool operated exclusively by me for my own X account(s). It stores my pre-written original posts, threads, and local images/videos, lets me review and explicitly approve every post before scheduling, publishes only my approved threads via the official v2 Posts and Media endpoints (`tweet.write`, `media`), and reads performance metrics for my own posts (`tweet.read`, `users.read`) into my private analytics table. It has no multi-user onboarding, no scraping, and no automated likes, follows, reposts, replies to third parties, or direct messages.

## Token lifetime and re-authorization

- Authorization codes expire after **30 seconds**; Ahem exchanges the code immediately inside `/oauth/callback/x`.
- Access tokens last **2 hours**.
- Because Ahem requests `offline.access`, X issues a refresh token so Ahem refreshes automatically before expiry (within `ahem.oauth.refresh-window`, default `PT30M`).
- Ahem persists whatever refresh token X returns on refresh, so rotation is handled safely.
- X refresh tokens are single use. Ahem refreshes one account at a time, also with more than one server instance, so a publication and the scheduled refresh that run together do not ask you to reconnect.

## Limits, pricing, and daily caps

### API pricing (pay-per-use credits)

Reference prices from [X API pricing](https://docs.x.com/x-api/getting-started/pricing) (checked 2026-12-17; prices are subject to change and the Developer Console rate card is authoritative):

| Operation | Reference price (USD) |
| --- | --- |
| `Post: Create` (`POST /2/tweets`) | `$0.015` per request |
| `Post: Create` (with URL) | `$0.200` per request |
| `Media Metadata` | `$0.005` per request |
| `Post: Read` (general) | `$0.005` per resource |
| Owned posts read (`GET /2/users/{id}/tweets`) | `$0.001` per resource |

A typical 3-post thread (opening post, image reply, and link reply) costs roughly **$0.23** (`$0.015 + $0.015 + $0.200`), plus any media upload cost. Whether media upload calls themselves are billed was not stated on the pricing page; check your Developer Console rate card.

Set `AHEM_NETWORKS_X_MONTHLY_BUDGET` to guard against accidental overspend. Each user has their own budget (`PUT /api/v1/me/settings`, see [Users](/docs/self-hosting/users/)); this variable is the default for users without one. Before publishing, Ahem sums the estimated X costs of that user for the current UTC month and blocks the publication if adding its estimate would exceed the budget.

### Media and rate limits

- **Images (`tweet_image`)**: up to 5 MB; up to 20 photos per post.
- **Videos (`tweet_video`)**: up to 20 minutes and 512 MB (6 hours and 16 GB for X Premium, enforced against the posting account at `POST /2/tweets`). Chunked upload v2 supports up to 10,000 segments at 8 MB max per segment.
- **Rate limits** ([X API v2 Rate Limits](https://docs.x.com/x-api/fundamentals/rate-limits)):
  - `POST /2/tweets`: 10,000 requests per 24 hours per app, 100 requests per 15 minutes per user.
  - `GET /2/users/:id/tweets`: 10,000 requests per 15 minutes per app, 900 requests per 15 minutes per user.
- **Ahem local daily cap**: default `30` posts per day per account (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X`).

## Compliance rules (ADR 0002)

- **Single use case**: X Developer Policy limits you to one use case (up to 3 apps strictly for dev/staging/prod). Never create multiple apps to bypass rate limits or budgets.
- **No engagement automation**: replies in Ahem are strictly self-authored replies to your own just-published tweet ID within a planned thread.
- **AI disclosure**: when a publication sets `aiGenerated=true`, Ahem sends `made_with_ai=true` on `POST /2/tweets`. If a post is sponsored, disclose it visibly in the post text.
- **Content deletion and disconnect**: X Developer Policy requires deleting stored X content within 24 hours of a user deletion/revocation request. Disconnecting an X account (`DELETE /api/v1/accounts/{id}`) immediately deletes stored tokens and account data.
- **Display**: published items display clickable permalinks (`https://x.com/{handle}/status/{id}`).

## Common errors and what Ahem shows

| HTTP / error | Cause | Ahem behavior |
| --- | --- | --- |
| `402` or type containing `credits-depleted` | X pay-per-use credits are exhausted. | Marked `NeedsAttention` (`X API credits depleted`). Does not retry automatically. |
| `429` with type containing `usage-capped` | Monthly usage cap reached in X Console. | Marked `NeedsAttention` (`X monthly usage cap reached`). Does not retry automatically. |
| `429` (rate limit) or `5xx` | Temporary rate limit or server error. | `Retryable`, honoring `retry-after` (seconds or timestamp), falling back to `x-rate-limit-reset`, then 1 minute. |
| `403` duplicate content | Duplicate post rejected by X. | Marked `Fatal` (never retried). |
| `401` | Access token invalid or revoked. | Marked `NeedsAttention` (`X access token is not valid; reconnect the account`). |
| Other `4xx` | Validation, permission, or media entitlement rejection (for example video too long for non-Premium account). | Marked `Fatal` with X's error detail. |
