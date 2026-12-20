---
title: Instagram
description: Meta Developer Portal setup with Instagram Login, public media gateway requirements, container limits, and compliance.
---

Ahem connects to a professional (Business or Creator) Instagram account using **Instagram Login** ([ADR 0004](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0004-instagram-login-type.md)) and publishes approved JPEG carousels and Reels via `graph.instagram.com`.

Facts in this guide were verified against the official Meta / Instagram documentation on 2026-12-17 and 2026-12-19 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md), [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md), and [ADR 0004](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0004-instagram-login-type.md).

## What you need

- A **professional** Instagram account (**Business** or **Creator**). Personal Instagram accounts cannot publish through the API and are rejected by Ahem at connect time.
- A Meta developer account.
- A **public HTTPS** origin exposing `/oauth/callback/` and `/public/media/`, configured as `AHEM_PUBLIC_BASE_URL`. See [Public access](/docs/self-hosting/public-access/).

No Facebook Page and no Meta Business portfolio are required with Instagram Login.

## Why Instagram Login (ADR 0004)

Meta documents two login families for Instagram publishing:

- **Instagram Login** (`www.instagram.com`, `api.instagram.com`, `graph.instagram.com`): no Facebook Page or Business portfolio required. Ahem passes `enable_fb_login=0` during authorization so the consent screen never switches to Facebook Login. Reels are submitted with `video_url` served by Ahem's public media gateway.
- **Facebook Login for Business**: requires a linked Facebook Page / Business portfolio and uses `upload_type=resumable` on `rupload.facebook.com` (not supported on Instagram Login).

If a future live test shows `video_url` fails for the video sizes you publish, revisit ADR 0004 rather than adding a second Meta app to work around quotas.

## Create the app step by step

1. In the Meta Developer Portal, create a new app and add the **Instagram** product.
2. Choose **API setup with Instagram Login** (not Facebook Login).
3. Add your own Business or Creator Instagram account as a tester / role on the app while in **Development mode**.
4. Configure the **Valid OAuth Redirect URI**:

   ```text
   {AHEM_PUBLIC_BASE_URL}/oauth/callback/instagram
   ```

5. Copy the Instagram **App ID** and **App Secret** into `deploy/.env`.

## Scopes

Default scopes requested by Ahem (`AHEM_NETWORKS_INSTAGRAM_SCOPES`):

- `instagram_business_basic`
- `instagram_business_content_publish`
- `instagram_business_manage_insights`

## Environment variables

```dotenv
AHEM_PUBLIC_BASE_URL=https://ahem.example.com
AHEM_NETWORKS_INSTAGRAM_ENABLED=true
AHEM_NETWORKS_INSTAGRAM_CLIENT_ID=<your-instagram-app-id>
AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET=<your-instagram-app-secret>
```

Optional overrides (all passed through `deploy/compose.yaml` except `SCOPES` and the daily cap):

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | Graph API version segment on `graph.instagram.com`. Recheck Meta's version table before upgrades; `v21.0` expires on 2027-01-21. |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic,instagram_business_content_publish,instagram_business_manage_insights` | Comma-separated scopes (not in Compose). |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | Whether published Reels also appear in the main feed. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | Thumbnail frame offset in milliseconds, used only when no custom cover is set. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | Delay between container status polls (Meta recommends once per minute for up to 5 minutes). |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | `#RRGGBB` fill color used when flattening transparent PNGs to JPEG. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG encoding quality (0 to 1) for Instagram slide and cover variants. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Conservative per-account daily post cap enforced locally by Ahem (not in Compose). |

## Public HTTPS media gateway requirement

Meta's servers fetch `image_url`, `video_url`, and `cover_url` over public HTTPS when creating containers. Ahem serves those files from `GET /public/media/{token}/{filename}` using HMAC-SHA256 signed URLs (`AHEM_PUBLIC_MEDIA_SIGNING_KEY`):

- Tokens only work while the publication is in `PUBLISHING` state and still references the asset.
- Default token TTL is `PT15M` (`AHEM_PUBLIC_MEDIA_TTL`). Reel video and cover links use a **25-hour** lifetime to span Meta's 24-hour container window while remaining unreachable once the publication leaves `PUBLISHING`.
- Responses set `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.
- If `AHEM_NETWORKS_INSTAGRAM_ENABLED=true` and `AHEM_PUBLIC_BASE_URL` is not `https`, Ahem logs a warning and reports it on the `Public media gateway` readiness check (readiness stays up so you can fix the URL).
- Images for Instagram must be JPEG. Prepare JPEG variants from PNG slides via `POST /api/v1/media/{id}/variants/jpeg`; Reel covers are converted automatically.

See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx configuration.

## What works without review

**Standard Access** (Development mode with your own Business/Creator account added as a tester/role) is enough to publish and read insights for accounts you own or manage. **Advanced Access** (App Review and Business Verification) is only required to serve external third-party accounts, which is outside Ahem's single-maintainer scope.

Suggested use-case description (from ADR 0002):

> Self-hosted single-user publishing and insights tool for my own professional (Business/Creator) Instagram account(s). Operated strictly by me in Standard Access / Development mode: publishes my pre-approved JPEG carousels and Reels via temporary signed media URLs (`instagram_business_content_publish`, `instagram_business_basic`) and retrieves insights (`instagram_business_manage_insights`) for my own published posts. No external users, no scraping, and no engagement automation.

## Token lifetime and re-authorization

- The authorization code is exchanged for a short-lived token (1 hour), which Ahem immediately exchanges for a **long-lived token (~60 days)** via `ig_exchange_token`.
- Meta has no separate refresh token. Ahem stores the long-lived token as both access and refresh token and calls `ig_refresh_token` only when the token is at least **24 hours old** and within **7 days of expiry**.
- **28-day unused permission rule**: Meta Platform Terms Sec 7.e.iii allows Meta to suspend or revoke unused permissions after **28 days** of inactivity. `GET /api/v1/accounts/health` reports a reminder hint and your current `content_publishing_limit` quota usage.

## Container limits, media specs, and daily caps

- **Containers**: expire after **24 hours**; maximum **400 containers per 24 hours** per account.
- **Published posts**: Meta's Content Publishing overview documents **100 API-published posts per 24 hours**, while a carousel subsection on the same page still mentions **50 posts per 24 hours**. Ahem checks `GET /{ig-user-id}/content_publishing_limit` before creating containers and enforces a conservative local cap of **10 posts per day** (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM`).
- **Carousels**: JPEG images only, 2 to 10 slides in Ahem (`InstagramCarouselPublisher`).
- **Reels**: MP4 or MOV, H.264 or HEVC, AAC audio up to 48 kHz, 23 to 60 fps, max width 1,920 px, duration 3 seconds to 15 minutes, max size **300 MB**. Optional JPEG cover up to **8 MB**.
- **Polling**: Ahem polls container status at `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` (default `1m`, capped at 1 minute) for up to **5 minutes** before timing out.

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
