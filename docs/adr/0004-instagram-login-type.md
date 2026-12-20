# ADR 0004: Instagram Login and video_url

- Status: Accepted
- Date: 2026-12-18
- Decided by: Matheus Oliveira

## Context

Issue #23 connects a professional Instagram account. The platform spike ([ADR 0001](0001-platform-capabilities.md)) left the login type open because it changes hosts, scopes, and how Reels are uploaded.

Two designs work with the documented APIs:

1. **Instagram Login** (`www.instagram.com` / `api.instagram.com` / `graph.instagram.com`). Scopes `instagram_business_basic`, `instagram_business_content_publish`, and `instagram_business_manage_insights`. No Facebook Page. Reels are created with `video_url` (an HTTPS URL from the public media gateway, #21, valid for 25 hours while the publication is active). `upload_type=resumable` is documented only for Facebook Login for Business.
2. **Facebook Login for Business** (`graph.facebook.com`). Supports resumable upload to `rupload.facebook.com`, and needs a Facebook Page linked to the Instagram account.

Ahem publishes one maintainer's own Business or Creator account, in Standard Access, with the account added on the Meta app. Files can be up to 300 MB ([ADR 0001](0001-platform-capabilities.md)). No live upload has shown `video_url` to be unreliable at that size. Platform terms ([ADR 0002](0002-platform-terms.md)) require official endpoints, a professional account, `content_publishing_limit` before publish, immediate deletion of stored Instagram data on disconnect, and a note that Meta can suspend permissions unused for 28 days.

## Decision

Use **design 1: Instagram Login**.

- Authorization: `https://www.instagram.com/oauth/authorize` with `enable_fb_login=0`, so the consent screen does not offer Facebook Login.
- Code exchange: form POST `https://api.instagram.com/oauth/access_token`, then `GET https://graph.instagram.com/access_token?grant_type=ig_exchange_token` for a long-lived token (about 60 days).
- Refresh: `GET https://graph.instagram.com/refresh_access_token?grant_type=ig_refresh_token`. The same long-lived token is stored as the access token and the refresh token. Refresh runs only when the token is at least 24 hours old and inside a 7 day window before expiry.
- Identity: `GET /{version}/me?fields=user_id,username,account_type`. Personal accounts are rejected with instructions to switch to a professional account in the Instagram app.
- Graph version: `ahem.networks.instagram.api-version`, default `v27.0` as of 2026-12-19. The [Instagram Graph API media reference](https://developers.facebook.com/docs/instagram-platform/instagram-graph-api/reference/ig-user/media) lists v27.0 as the latest version; the [general Graph API versions table](https://developers.facebook.com/docs/graph-api/changelog/versions) still lists v26.0, so recheck both before each release. Version v21.0 expires on 2027-01-21.
- Account health reports `content_publishing_limit` (posts used in the quota window against the limit) and a hint about Meta's 28 day unused-permission rule.
- Graph error handling honors `Retry-After` seconds or HTTP dates and the maximum `estimated_time_to_regain_access` in `X-Business-Use-Case-Usage`; policy and permission rejections are not retried.
- Issue **#25 publishes Reels with `video_url`** through the public media gateway (#21). It does not send `upload_type=resumable` and does not call `rupload.facebook.com`.

Limits to honour in #24 and #25: containers expire after 24 hours, 400 containers per 24 hours, 100 published posts per 24 hours. The local cap stays at 10 posts per day (`ahem.publishing.network-daily-caps.instagram`).

If a live Reel test shows `video_url` fails for the file sizes Ahem sends, revisit this ADR before switching to Facebook Login for Business. Do not add a second Meta app to work around a quota.

## Consequences

- The Meta app is an Instagram product with Instagram Login, not a Facebook Login product. No Facebook Page is required.
- #25's upload step is a container create with `video_url`, then status polling, then media publish. The resumable session described in earlier notes does not apply.
- Disconnect (`DELETE /api/v1/accounts/{id}`) already deletes vault credentials and the account row, which is the stored profile. Insights cached later (#30) must be deleted on the same path.
- Graph calls stay on `graph.instagram.com` at the configured version. One error mapper turns token errors (code 190) into a reconnect result, transient unknown errors (code 1), rate limits (codes 4, 17, 32, 613), and HTTP 429/5xx responses into `Retryable` while honoring `Retry-After`; permission errors (code 10 and 200-299) become `NeedsAttention`, and other Graph errors become `Fatal`.

## Alternatives considered

| Option | Why not |
|--------|---------|
| Facebook Login for Business and resumable upload | Needs a linked Facebook Page and different hosts and scopes. `video_url` is the documented Instagram Login path and is enough until a live test shows otherwise. |
| Unversioned Graph host only | Publishing and quota calls should follow `ahem.networks.instagram.api-version` so a Meta version bump is configuration. Token exchange and refresh stay on the unversioned paths the login guide documents. |
