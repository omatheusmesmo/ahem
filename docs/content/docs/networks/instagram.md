---
title: Instagram
description: Meta Developer Portal setup with Instagram Login, public media gateway requirements, container limits, and compliance.
---

Ahem connects to a professional (Business or Creator) Instagram account using **Instagram Login** ([ADR 0004](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0004-instagram-login-type.md)) and publishes approved single images, JPEG carousels and Reels via `graph.instagram.com`.

The reference sections were verified against the official Meta / Instagram documentation on 2026-12-17 and 2026-12-19 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md), [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md), and [ADR 0004](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0004-instagram-login-type.md).

The walkthrough (Before you start to If connecting fails) was checked against the official pages it links, on the date next to each link. Meta's dashboard changes often: if a label differs, follow the official page.

**New Meta apps may not offer this setup.** An app created on 2026-12-24 with the use case **Manage messaging and content on Instagram** showed only **API setup with unified login** (it asks for a business portfolio) and **API setup with Facebook login** (marked obsolete) under **Use cases** > **Customize**, and no **API setup with Instagram login**. Ahem does not support unified login yet ([issue 402](https://github.com/omatheusmesmo/ahem/issues/402)): its tokens are of another kind and are used on `graph.facebook.com` ([Instagram API with unified login](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-unified-login/), checked 2026-12-24). If your app has no Instagram login setup, the steps below cannot be completed with it.

There are two ways to connect. For your own professional account, [pasting a token](#the-short-path-paste-a-token) is the short one. [Authorizing with OAuth](#the-other-path-oauth) is the other.

## Before you start

- A **professional** Instagram account (**Business** or **Creator**). Personal accounts cannot publish through the API and Ahem refuses them when you connect. To switch, in the Instagram app open **Settings and activity**, then **Account type and tools**.
- The account must be public to be added to the app ([Create a Meta app for the Instagram API](https://developers.facebook.com/documentation/instagram-platform/create-an-instagram-app), checked 2026-12-23).
- A Meta developer account.
- The `approver` role in Ahem and an authenticator app: saving and connecting need a fresh second factor.
- A **public HTTPS** origin exposing `/public/media/`, which Meta downloads from, set by whoever runs the server as `AHEM_PUBLIC_MEDIA_BASE_URL` (unset, it is `AHEM_PUBLIC_BASE_URL`). See [Public access](/docs/self-hosting/public-access/). Both ways need it.
- For OAuth only: an `https` callback address, `AHEM_PUBLIC_BASE_URL`. Only your browser follows it.

No Facebook Page and no Meta Business portfolio are needed to use Instagram Login with your own account.

## Create the app step by step

The steps below follow [Create a Meta app for the Instagram API](https://developers.facebook.com/documentation/instagram-platform/create-an-instagram-app) (checked 2026-12-23; the page is dated 2025-05-14) and [Get started](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/get-started) (checked 2026-12-23).

1. Open the [Meta App Dashboard](https://developers.facebook.com/apps/) and press **Create App**.
2. Connecting a business is only needed to publish the app: it can be left for later.
3. For the use case choose **Other**, for the app type **Business**, then give a name and a contact email.
4. On the **Instagram** product press **Set up**. **API setup with Instagram login** is added.
5. Under **Generate access tokens**, add your Instagram account and sign in to it. Accounts are managed later under **App Roles** > **Roles** or **Instagram** > **API setup with Instagram login**.
6. The app needs `instagram_business_basic` and `instagram_business_content_publish`, and `instagram_business_manage_insights` for metrics.

## The short path: paste a token

For your own professional account, Meta says no login flow has to be implemented: the App Dashboard generates a long-lived token, valid for 60 days, next to the account ([Instagram Platform overview](https://developers.facebook.com/docs/instagram-platform/overview) and [Get started](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/get-started), checked 2026-12-22, see [ADR 0008](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0008-connecting-accounts.md)). With that token Ahem needs no redirect URL, no `AHEM_PUBLIC_BASE_URL` reachable by anyone but you and no app secret. It does not remove the public media address.

1. Create the app and add your account to it (steps 1 to 6 [above](#create-the-app-step-by-step)).
2. In the App Dashboard, press **Generate token** next to the account and copy it.
3. In Ahem, open **Accounts**, then **Paste a token from the Meta App Dashboard** in the Instagram panel, paste it in **Access token** and press **Connect with the token**. If Ahem asks you to **Confirm your identity** first, paste the token again after it.
4. Ahem answers **Account connected with the token.**

The CLI reads the token from a file or from standard input, never from an argument:

```shell
ahem accounts connect-token instagram --token-file instagram-token.txt
```

Delete the file afterwards. Over the API, `POST /api/v1/accounts/connect/instagram/token` takes `{"token":"..."}` with an `approver` key and the `X-Ahem-Totp` header.

Ahem asks Instagram which account the token belongs to and refuses a personal account. It cannot check the publishing permission: a token without it connects and then fails to publish. The token is stored encrypted and never shown again.

Instagram does not say when a pasted token ends, so Ahem shows 7 days until it renews the token, which it does once the token has been in Ahem for 24 hours. From then on the date is the one Instagram gave. Paste a freshly generated token: one that is about to end can expire before that first renewal. To connect again, generate a new token and paste it in the same place (**Reconnect** on the account takes you there, unless the server has an Instagram app of its own).

## The other path: OAuth

Use it when you prefer to authorize in the browser. It needs the `https` callback address and the app secret.

1. Copy the **Redirect URL to register in your developer app** from the Instagram panel of the **Accounts** page. It ends in `/oauth/callback/instagram`.
2. In the App Dashboard, under **3. Set up Instagram business login**, press **Set up**, enter the redirect URL and **Save**. Add further ones under **Business login settings** > **OAuth redirect URIs** ([source](https://developers.facebook.com/documentation/instagram-platform/create-an-instagram-app), checked 2026-12-23).
3. Under **Business login settings** copy the **Instagram App ID** (the client id) and the **Instagram app secret** (the client secret) ([Business login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login), checked 2026-12-23). Meta says never to expose or share the secret (same page).
4. Enter them in Ahem as below.

## Give Ahem the credentials

The **Instagram** panel of the **Accounts** page needs the `approver` role.

1. In the panel, open **Add your developer app**, fill **Client id** and **Client secret**, then **Save**. If your last second factor check is older than 15 minutes, Ahem shows **Confirm your identity** first: enter a **Verification code or recovery code**, **Confirm**, then enter the two values again, because the form is not kept.
2. Ahem answers **Developer app saved.** The secret is stored encrypted and never shown again. No restart is needed.

The form checks only that each value has no spaces or special characters inside. Instagram checks the values themselves when you authorize. The same is available over the API with `PUT /api/v1/me/network-apps/instagram`.

## Authorize

1. Press **Continue to Instagram authorization** at the top of the page (or **Connect Instagram with your app** in the panel later).
2. Sign in to Instagram with the professional account and allow the permissions.
3. Instagram sends your browser back and the account appears in the panel, with **Connection expires** and **Renewal**.

Open Ahem at the same address as the redirect URL: the sign-in cookie of another address does not come back with you.

## How long the connection lasts

A long-lived token lasts 60 days and Ahem renews it, once it is at least 24 hours old; a token that is not renewed within 60 days expires for good ([Business login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login), checked 2026-12-22). See [When a connection ends](/docs/networks/#when-a-connection-ends).

- The authorization code is exchanged for a short-lived token (1 hour), which Ahem immediately exchanges for a **long-lived token (~60 days)** via `ig_exchange_token`.
- Meta has no separate refresh token. Ahem stores the long-lived token as both access and refresh token and calls `ig_refresh_token` only when the token is at least **24 hours old** and within **7 days of expiry**.
- **28-day unused permission rule**: Meta Platform Terms Sec 7.e.iii allows Meta to suspend or revoke unused permissions after **28 days** of inactivity. `GET /api/v1/accounts/health` reports a reminder hint and your current `content_publishing_limit` quota usage.

## If connecting fails

Before it sends you to Instagram, the Accounts page checks the address of the server and lists what to change in the panel; [Checks before connecting](/docs/networks/#checks-before-connecting) has the rules. If Instagram sends you back without a connection, Ahem shows **Instagram was not connected** with the cause:

| What Ahem says | What to do |
| --- | --- |
| This Instagram account is personal. | Switch it to a professional account (Creator or Business) and connect again. |
| Your developer app is not allowed to do this: its type or its products do not match. | Use a Meta app with the Instagram product and Instagram business login, add your account to it, and register the redirect URL. |
| The request was declined at Instagram, or the sign-in was cancelled. | Connect again and approve every permission. |
| Instagram refused the callback address. It may differ from the one registered in your developer app, or the authorization code expired. | Register exactly the address the page shows, then connect again. |
| Instagram did not accept the client id and client secret. | Copy both again from Business login settings, save them in Ahem and connect again. To change the client id, disconnect the accounts of the app first. |
| The authorization code expired or was already used. | Connect again and do not reload the page that comes back from Instagram. |
| Instagram could not finish the request right now. | Wait a few minutes and connect again. |
| The connection did not finish. | Start it again from the Accounts page, signed in at the address of the redirect URL. Check that the app has that redirect URL. |

A pasted token that is not accepted shows a message on the Accounts page instead: **Nothing was connected.** It says whether the token was refused, was not pasted alone, or belongs to a personal account. Generate a new token and paste it again. Errors that appear later are in [Common errors and what Ahem shows](#common-errors-and-what-ahem-shows).

## Server app from environment variables

The variables give the server a default app, used by the instance administrator (other users save their own app, unless `AHEM_NETWORKS_INSTAGRAM_SHARED_APP_ENABLED` is on). A change needs a restart, and the Accounts page says when a network is set up this way. An app saved in the web UI takes precedence for its owner.

`AHEM_PUBLIC_BASE_URL` and `AHEM_PUBLIC_MEDIA_BASE_URL` stay variables in both cases.

```dotenv
AHEM_PUBLIC_BASE_URL=https://ahem.example.com
AHEM_NETWORKS_INSTAGRAM_ENABLED=true
AHEM_NETWORKS_INSTAGRAM_CLIENT_ID=<your-instagram-app-id>
AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET=<your-instagram-app-secret>
```

Optional overrides, set in `deploy/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | Graph API version segment on `graph.instagram.com`. Recheck Meta's version table before upgrades; `v21.0` expires on 2027-01-21. |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic,instagram_business_content_publish,instagram_business_manage_insights` | Comma-separated scopes. |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | Whether published Reels also appear in the main feed. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | Thumbnail frame offset in milliseconds, used only when no custom cover is set. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | Delay between container status polls (Meta recommends once per minute for up to 5 minutes). |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | `#RRGGBB` fill color used when flattening transparent PNGs to JPEG. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG encoding quality (0 to 1) for Instagram slide and cover variants. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Conservative per-account daily post cap enforced locally by Ahem. |

## Why Instagram Login (ADR 0004)

Meta documents two login families for Instagram publishing:

- **Instagram Login** (`www.instagram.com`, `api.instagram.com`, `graph.instagram.com`): no Facebook Page or Business portfolio required. Ahem passes `enable_fb_login=0` during authorization so the consent screen never switches to Facebook Login. Reels are submitted with `video_url` served by Ahem's public media gateway.
- **Facebook Login for Business**: requires a linked Facebook Page / Business portfolio and uses `upload_type=resumable` on `rupload.facebook.com` (not supported on Instagram Login).

If a future live test shows `video_url` fails for the video sizes you publish, revisit ADR 0004 rather than adding a second Meta app to work around quotas.

## Scopes

Default scopes requested by Ahem (`AHEM_NETWORKS_INSTAGRAM_SCOPES`):

- `instagram_business_basic`
- `instagram_business_content_publish`
- `instagram_business_manage_insights`

## Public HTTPS media gateway requirement

Meta's servers fetch `image_url`, `video_url`, and `cover_url` over public HTTPS when creating containers. Ahem serves those files from `GET /public/media/{token}/{filename}` using HMAC-SHA256 signed URLs (`AHEM_PUBLIC_MEDIA_SIGNING_KEY`):

- Tokens only work while the publication is in `PUBLISHING` state and still references the asset.
- Default token TTL is `PT15M` (`AHEM_PUBLIC_MEDIA_TTL`). Reel video and cover links use a **25-hour** lifetime to span Meta's 24-hour container window while remaining unreachable once the publication leaves `PUBLISHING`.
- Responses set `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.
- If `AHEM_NETWORKS_INSTAGRAM_ENABLED=true` and the public media address is not `https`, Ahem logs a warning and reports it on the `Public media gateway` readiness check (readiness stays up so you can fix the URL).
- Images for Instagram must be JPEG. Ahem converts PNG images, slides and Reel covers to JPEG when it publishes them; `POST /api/v1/media/{id}/variants/jpeg` prepares a variant in advance.

See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx configuration.

## What works without review

**Standard Access** (Development mode with your own Business/Creator account added as a tester/role) is enough to publish and read insights for accounts you own or manage. **Advanced Access** (App Review and Business Verification) is only required to serve external third-party accounts, which is outside Ahem's single-maintainer scope.

Suggested use-case description (from ADR 0002):

> Self-hosted single-user publishing and insights tool for my own professional (Business/Creator) Instagram account(s). Operated strictly by me in Standard Access / Development mode: publishes my pre-approved JPEG images, carousels and Reels via temporary signed media URLs (`instagram_business_content_publish`, `instagram_business_basic`) and retrieves insights (`instagram_business_manage_insights`) for my own published posts. No external users, no scraping, and no engagement automation.

## Container limits, media specs, and daily caps

- **Containers**: expire after **24 hours**; maximum **400 containers per 24 hours** per account.
- **Published posts**: Meta's Content Publishing overview documents **100 API-published posts per 24 hours**, while a carousel subsection on the same page still mentions **50 posts per 24 hours**. Ahem checks `GET /{ig-user-id}/content_publishing_limit` before creating containers and enforces a conservative local cap of **10 posts per day** (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM`).
- **Single images** (`INSTAGRAM_IMAGE`): see [Single image posts](#single-image-posts).
- **Carousels**: JPEG images only, 2 to 10 slides in Ahem (`InstagramCarouselPublisher`).
- **Reels**: MP4 or MOV, H.264 or HEVC, AAC audio up to 48 kHz, 23 to 60 fps, max width 1,920 px, duration 3 seconds to 15 minutes, max size **300 MB**. Optional JPEG cover up to **8 MB**.
- **Polling**: Ahem polls container status at `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` (default `1m`, capped at 1 minute) for up to **5 minutes** before timing out.

## Single image posts

`INSTAGRAM_IMAGE` publishes one image with a caption: one media container and one `media_publish` call. The limits below were checked against Meta's [IG User Media reference](https://developers.facebook.com/docs/instagram-platform/instagram-graph-api/reference/ig-user/media) and [content publishing guide](https://developers.facebook.com/docs/instagram-platform/content-publishing) on 2026-12-21.

| Property | Limit |
| --- | --- |
| Images | Exactly one PNG or JPEG. PNG is sent as a JPEG variant (`AHEM_MEDIA_INSTAGRAM_JPEG_*`). |
| Source file | At most 30 MiB. The JPEG that is sent is at most 8 MiB (Meta: 8 MB). |
| Aspect ratio | 4:5 to 1.91:1. |
| Width | At least 320 pixels (Meta would scale a smaller image up, Ahem refuses it). Meta scales images wider than 1440 pixels down. |
| Caption | At most 2200 characters, 30 hashtags and 20 `@` mentions. |
| Alt text | Optional, at most 1000 characters. |

Alt text is set with `altText` on the publication item (REST and MCP), `ahem pub create --alt-text-file`, the edit screen of the web UI, or an `alt.txt` file in a kit. Other formats refuse it.

In a series kit, the folder suffix is `instagram-image` and it holds `caption.txt`, one `image.png`, `image.jpg` or `image.jpeg`, and optionally `alt.txt`.

Insights are the same as for a carousel (`AHEM_NETWORKS_INSTAGRAM_INSIGHTS_CAROUSEL_METRICS`): `views`, `reach`, `likes`, `comments`, `shares`, `saved`, `total_interactions`, `profile_visits` and `follows`. Watch time exists for Reels only. The post counts against the same publishing quota and daily cap as carousels and Reels.

## Duplicate check before publishing

Before `media_publish`, Ahem reads the account's recent media once (`GET /{ig-user-id}/media` with `limit=100`) to see whether an earlier attempt already published this publication. A post with the same caption, dated within 5 minutes of the moment the container was ready, is adopted instead of published twice.

Without such a post, Ahem publishes. The exception is a full page of 100 entries that does not reach back to the start of that window, or that has an entry without a readable timestamp: a matching post could be further back, so the publication is marked `NeedsAttention` and you check the account before retrying. The number of posts on the account does not matter otherwise.

Meta's [IG User Media reference](https://developers.facebook.com/documentation/instagram-platform/instagram-graph-api/reference/ig-user/media), read on 2026-12-21, documents that the edge returns at most the 10,000 most recently created media. It states neither the order of the results nor the maximum `limit`. Ahem does not depend on the order within the page, and assumes that the first page holds the newest media.

## Compliance rules (ADR 0002)

- **Mandatory human approval**: `AHEM_APPROVAL_REQUIRED=false` never bypasses approval for Instagram. Both `PublicationDispatcher` and `PublicationStepTransactions` enforce `APPROVED` status unconditionally for Instagram.
- **AI disclosure**: when `aiGenerated=true`, Ahem sends `is_ai_generated=true` on container creation (on carousels, only on the parent carousel container). If Meta rejects the `is_ai_generated` parameter (code `100`), Ahem opens a fallback manual task (`INSTAGRAM_AI_LABEL`). Confirm once with a private test Reel that the Instagram "AI info" label renders as expected.
- **No engagement automation**: no automated likes, comments, follows, or DMs.
- **Disconnect purge**: `DELETE /api/v1/accounts/{id}` immediately deletes stored tokens and account data.
- **Sponsored content**: include sponsorship disclosures directly in the caption when applicable.

## Common errors and what Ahem shows

| Graph error / HTTP | Cause | Ahem behavior |
| --- | --- | --- |
| Personal account at connect | Account type is neither `BUSINESS` nor `MEDIA_CREATOR`. | Rejected with instructions to switch to a Creator or Business account in the Instagram app and reconnect. |
| Code `190` | Invalid or expired token. | Marked `NeedsAttention` (`Reconnect the account.`). |
| Codes `1`, `4`, `17`, `32`, `613`, or HTTP `429`/`5xx` | Transient error or rate limit / throttling. | `Retryable`, honoring the longer of `Retry-After` (seconds or HTTP date) and the maximum `estimated_time_to_regain_access` from `X-Business-Use-Case-Usage`. |
| Code `10` or `200`-`299` | Missing or revoked permission (including after 28 days of inactivity). | Marked `NeedsAttention` with Meta's error message. |
| Code `100` rejecting `is_ai_generated` | Parameter rejected for the account or media type. | Falls back to opening manual task `INSTAGRAM_AI_LABEL`. |
| Other Graph errors | Invalid media URL, unsupported codec/dimensions, or policy rejection. | Marked `Fatal` (never retried). Public media tokens and access tokens are redacted from stored error details. |
