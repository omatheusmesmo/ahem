---
title: X
description: Developer app setup, OAuth 2.0 PKCE, pricing guardrails, and compliance rules for X.
---

Ahem connects to X with OAuth 2.0 Authorization Code flow with PKCE and publishes approved original posts and self-authored threads using the official X API v2 Posts and Media endpoints.

## TL;DR

1. In Ahem, open **Accounts** and copy the redirect URL of the X panel. It ends in `/oauth/callback/x`.
2. At [console.x.com](https://console.x.com), create an app and set up OAuth 2.0 as **Web App** or **Automated App / Bot** with that redirect URL.
3. Copy the OAuth 2.0 **Client ID** and **Client Secret**. Ignore the Consumer Key, the API Key and the Bearer Token.
4. Buy credits and set a spending limit: X bills each request.
5. In Ahem, **Add your developer app**, **Save**, then **Continue to X authorization**.

A post holds 280 weighted characters, or 25,000 when the account has [X Premium](#long-posts-with-x-premium). Ahem learns that when you connect the account and asks X again once a day.

The reference sections were verified against the official X documentation on 2026-12-17 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md) and [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md).

The walkthrough (Before you start to If connecting fails) was checked against the official pages it links, on the date next to each link. The portal changes often: if a label differs, follow the official page.

## Before you start

- An X account.
- Credits in the X Developer Console: X bills each request, so you buy them before Ahem can publish ([X API pricing](https://docs.x.com/x-api/getting-started/pricing), checked 2026-12-23).
- The `approver` role in Ahem and an authenticator app: saving an app and connecting need a fresh second factor.
- A callback address, `AHEM_PUBLIC_BASE_URL`, set by whoever runs the server. X documents `https` in production and `http://127.0.0.1` (not `localhost`) for development ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23). Only your browser follows it. Whether X accepts a private network name is not tested.

## Create the app step by step

First copy the **Redirect URL to register in your developer app** from the X panel of the **Accounts** page. It ends in `/oauth/callback/x`.

1. Open the Developer Console at [console.x.com](https://console.x.com) and sign in with your X account. Accept the Developer Agreement and Policy if asked ([Getting access](https://docs.x.com/x-api/getting-started/getting-access), checked 2026-12-23).
2. Create an app (**Create App** or **New App**) and give it a name, a description and a use case ([Developer apps](https://docs.x.com/fundamentals/developer-apps), [Getting access](https://docs.x.com/x-api/getting-started/getting-access), checked 2026-12-23). Write a use case that is true for you: the suggestion is under [What works without review](#what-works-without-review).
3. Set up OAuth 2.0 with the app type **Web App** or **Automated App / Bot**. Both are confidential clients and get a client secret. Ahem sends the Client ID and Client Secret in an `Authorization: Basic` header to the token and revocation endpoints, never in the request body. Do not choose **Native App** or **Single Page App** ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23).
4. Add the redirect URL to the callback URLs of the app. It has to match exactly, trailing slash included, and an app holds at most 10 ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23). If the form also asks for a website address, give your project or personal site.
5. Copy the **Client ID** and **Client Secret** of OAuth 2.0. They exist only after step 3. The **Consumer Key** and its secret (also called API Key), shown when the app is created, belong to OAuth 1.0a, and the **Bearer Token** is for requests without a user: Ahem takes none of them. The console shows credentials once ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23). Never commit them.
6. Buy credits and set a **Spending limit**. Requests are blocked when it is reached, until the next billing cycle. Auto-recharge is optional, with a **Recharge amount** and a **Trigger threshold** ([X API pricing](https://docs.x.com/x-api/getting-started/pricing), checked 2026-12-23).

Do not configure OAuth 1.0a. X documents it as disabled for new apps and scheduled to retire on 2027-03-31 ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23).

## Give Ahem the credentials

The **X** panel of the **Accounts** page needs the `approver` role.

1. In the panel, open **Add your developer app**, fill **Client id** and **Client secret**, then **Save**. If your last second factor check is older than 15 minutes, Ahem shows **Confirm your identity** first: enter a **Verification code or recovery code**, **Confirm**, then enter the two values again, because the form is not kept.
2. Ahem answers **Developer app saved.** The secret is stored encrypted and never shown again. No restart is needed.

The form checks only that each value has no spaces or special characters inside. X checks the values themselves when you authorize. The same is available over the API with `PUT /api/v1/me/network-apps/x`.

## Authorize

1. Press **Continue to X authorization** at the top of the page (or **Connect X with your app** in the panel later).
2. Sign in to X with the account you want to publish with and approve the permissions.
3. X sends your browser back and the account appears in the panel, with **Connection expires** and **Renewal**.

Open Ahem at the same address as the redirect URL: the sign-in cookie of another address does not come back with you.

## How long the connection lasts

The connection has no fixed date while Ahem keeps renewing it: see [When a connection ends](/docs/networks/#when-a-connection-ends). X documents that a refresh token lasts about 6 months and is used once ([source](https://docs.x.com/fundamentals/authentication/oauth-2-0/oauth-1-0a-token-exchange), checked 2026-12-22).

- Authorization codes expire after **30 seconds**; Ahem exchanges the code immediately inside `/oauth/callback/x`.
- Access tokens last **2 hours**.
- Because Ahem requests `offline.access`, X issues a refresh token so Ahem refreshes automatically before expiry (within `ahem.oauth.refresh-window`, default `PT30M`).
- Ahem persists whatever refresh token X returns on refresh, so rotation is handled safely.
- X refresh tokens are single use. Ahem refreshes one account at a time, also with more than one server instance, so a publication and the scheduled refresh that run together do not ask you to reconnect.

## Long posts with X Premium

X says a post holds "At most 280 characters unless the account has X Premium" ([Create Post](https://docs.x.com/x-api/posts/create-post), checked 2026-12-25), and its changelog of 2024-08-20 gives longform posts a length of 25,000 characters ([changelog](https://docs.x.com/changelog), checked 2026-12-25).

**How to enable it:** there is no setting. Ahem asks X for the `subscription_type` of the account, with the scopes it already requests. `Basic`, `Premium` and `PremiumPlus` allow long posts, anything else keeps 280. The panel shows the **Post limit** of each X account.

**When the limit is refreshed:** when you connect the account, and after that when Ahem renews its access token, at most once every 24 hours per account. So an account connected before this was added, or a Premium subscription bought or ended later, is picked up within about a day while the connection is being renewed. **Reconnect** the account from the Accounts page to apply it at once. If X does not answer, or its answer has no `subscription_type`, Ahem keeps the stored value, logs `account.long_posts_check_failed` when the request fails, and asks again a day later. The renewal and your publications are not affected.

The limit is once a day because X bills reads: [X API pricing](https://docs.x.com/x-api/getting-started/pricing) lists a user read at `$0.010` per resource and says a resource is billed once per UTC day, without promising it (checked 2026-12-25). It does not say how it bills `GET /2/users/me`. At that price the daily check costs at most about `$0.30` per account in 30 days.

For such an account, composing keeps a text of up to 25,000 characters in one post and splits into a thread only above that. Set the items of a publication yourself if you prefer a thread. Ahem counts weighted characters for long posts too (a link counts 23, emoji and CJK count 2). X documents that counting for the 280 limit and does not say whether it applies above it, so Ahem may refuse a text that X would accept.

**What is refused:** Ahem refuses a text over the limit of the account before anything is sent. If X refuses a post longer than 280 characters with HTTP 400 or 403, for example because Premium ended since Ahem last asked, the publication fails, the message names X Premium as the likely cause next to what X said, and Ahem does not retry. X does not document the answer it gives in this case.

`GET /api/v1/formats` shows both limits (`maxText` and `maxTextLongPosts`), or the limit of one account with `?accountId=`. The account API and `ahem accounts` show `longPosts`.

## If connecting fails

Before it sends you to X, the Accounts page checks the address of the server and lists what to change in the panel; [Checks before connecting](/docs/networks/#checks-before-connecting) has the rules. If X sends you back without a connection, Ahem shows **X was not connected** with the cause:

| What Ahem says | What to do |
| --- | --- |
| The request was declined at X, or the sign-in was cancelled. | Connect again and approve every permission. |
| X refused the callback address. It may differ from the one registered in your developer app, or the authorization code expired. | Register exactly the address the page shows, then connect again. |
| Your developer app is not allowed to do this: its type or its products do not match. | In the X Developer Console, set the app type to Web App, Automated App or Bot, turn on OAuth 2.0 with read and write access, and register the redirect URL. |
| X did not accept the client id and client secret. | Copy both again from the Developer Console, save them in Ahem and connect again. To change the client id, disconnect the accounts of the app first. |
| The authorization code expired or was already used. | Connect again and do not reload the page that comes back from X. |
| X could not finish the request right now. | Wait a few minutes and connect again. |
| X accepted the sign-in but refused to say which account it is. | Check the app, its access and its credits in the X Developer Console, then connect again. |
| The connection did not finish. | Start it again from the Accounts page, signed in at the address of the redirect URL. Check that the app has that redirect URL. |

Errors that appear later, while publishing (credits, limits, an expired token), are in [Common errors and what Ahem shows](#common-errors-and-what-ahem-shows).

## Server app from environment variables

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

## Scopes

Ahem requests these OAuth 2.0 scopes during authorization (`XOAuthProvider`):

- `tweet.read`
- `tweet.write`
- `users.read`
- `media` (replaces the deprecated alias `media.write`; existing `media.write` tokens continue to work)
- `offline.access` (required so X issues a refresh token)

## What works without review

Under X's Pay-Per-Use access, no separate enterprise review is required to connect your own account with OAuth 2.0 PKCE once the app is created, provided your written use-case description is accurate and you do not deviate materially from it.

Suggested use-case description (from ADR 0002):

> Ahem is a private, self-hosted publishing tool operated exclusively by me for my own X account(s). It stores my pre-written original posts, threads, and local images/videos, lets me review and explicitly approve every post before scheduling, publishes only my approved threads via the official v2 Posts and Media endpoints (`tweet.write`, `media`), and reads performance metrics for my own posts (`tweet.read`, `users.read`) into my private analytics table. It has no multi-user onboarding, no scraping, and no automated likes, follows, reposts, replies to third parties, or direct messages.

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

Set `AHEM_NETWORKS_X_MONTHLY_BUDGET` to guard against accidental overspend. Each user has their own budget (`PUT /api/v1/me/settings`, see [Users](/docs/self-hosting/users/)); this variable is the default for users without one. Before publishing, Ahem sums the estimated X costs of that user for the current UTC month and blocks the publication if adding its estimate would exceed the budget. Publications from a kit import are priced too.

### Media and rate limits

- **Images (`tweet_image`)**: up to 5 MB; up to 20 photos per post. In a thread, each post has its own 20.
- **Videos (`tweet_video`)**: up to 20 minutes and 512 MB (6 hours and 16 GB for X Premium, enforced against the posting account at `POST /2/tweets`). Chunked upload v2 supports up to 10,000 segments at 8 MB max per segment.
- **Rate limits** ([X API v2 Rate Limits](https://docs.x.com/x-api/fundamentals/rate-limits)):
  - `POST /2/tweets`: 10,000 requests per 24 hours per app, 100 requests per 15 minutes per user.
  - `GET /2/users/:id/tweets`: 10,000 requests per 15 minutes per app, 900 requests per 15 minutes per user.
  - `GET /2/users/me`: 75 requests per 15 minutes per user.
- **Ahem local daily cap**: default `30` posts per day per account (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X`).

## Compliance rules (ADR 0002)

- **Single use case**: X Developer Policy limits you to one use case (up to 3 apps strictly for dev/staging/prod). Never create multiple apps to bypass rate limits or budgets.
- **No engagement automation**: replies in Ahem are strictly self-authored replies to your own just-published tweet ID within a planned thread.
- **AI disclosure**: when a publication sets `aiGenerated=true`, Ahem sends `made_with_ai=true` on `POST /2/tweets`. If a post is sponsored, disclose it visibly in the post text.
- **Content deletion and disconnect**: X Developer Policy requires deleting stored X content within 24 hours of a user deletion/revocation request. Disconnecting an X account (`DELETE /api/v1/accounts/{id}`) immediately deletes stored tokens and account data, and revokes both the refresh token and the access token at X (`POST /2/oauth2/revoke`, with the same `Authorization: Basic` header of the app that connected the account). If X cannot be reached or refuses, the account is disconnected all the same and an `account.revoke_failed` log line says so: you can then remove the access on the [connected apps page](https://x.com/settings/connected_apps) of X.
- **Display**: published items display clickable permalinks (`https://x.com/{handle}/status/{id}`).

## Common errors and what Ahem shows

| HTTP / error | Cause | Ahem behavior |
| --- | --- | --- |
| `402` or type containing `credits-depleted` | X pay-per-use credits are exhausted. | Marked `NeedsAttention` (`X API credits depleted`). Does not retry automatically. |
| `400` or `403` on a post longer than 280 characters | Usually an account without X Premium, see [Long posts](#long-posts-with-x-premium). | `Fatal`, the message names the likely cause. Does not retry. |
| `429` with type containing `usage-capped` | Monthly usage cap reached in X Console. | Marked `NeedsAttention` (`X monthly usage cap reached`). Does not retry automatically. |
| `429` (rate limit) or `5xx` | Temporary rate limit or server error. | `Retryable`, honoring `retry-after` (seconds or timestamp), falling back to `x-rate-limit-reset`, then 1 minute. |
| `403` duplicate content | Duplicate post rejected by X. | Marked `Fatal` (never retried). |
| `401` | Access token invalid or revoked. | Marked `NeedsAttention` (`X access token is not valid; reconnect the account`). |
| Other `4xx` | Validation, permission, or media entitlement rejection (for example video too long for non-Premium account). | Marked `Fatal` with X's error detail. |
