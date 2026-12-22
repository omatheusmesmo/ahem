# Developer apps checklist

Companion to [0001-platform-capabilities.md](0001-platform-capabilities.md). Facts were checked on 2026-12-17; each section links to the official page. Replace `{public-base-url}` with the public HTTPS base URL where Ahem is reachable.

## Redirect URI convention

`{public-base-url}/oauth/callback/{network}`

| Network | Slug | Redirect URI |
|---------|------|--------------|
| X | `x` | `{public-base-url}/oauth/callback/x` |
| LinkedIn | `linkedin` | `{public-base-url}/oauth/callback/linkedin` |
| Instagram | `instagram` | `{public-base-url}/oauth/callback/instagram` |
| YouTube | `youtube` | `{public-base-url}/oauth/callback/youtube` |

The slugs are a choice made in this spike: the issue fixed the pattern but not the values.

General rules found on the official pages:

- X validates the callback URL by exact match, and the authorization code lives 30 seconds.
- LinkedIn requires absolute URLs, and query parameters are ignored when matching. Use HTTPS and no `#`.
- Use the same value in the developer portal and in `application.properties`. A trailing slash or a different port is a mismatch.

## 1. X (Twitter)

Source: https://docs.x.com/fundamentals/authentication/oauth-2-0/authorization-code and https://docs.x.com/x-api/getting-started/pricing (checked 2026-12-17).

- [ ] Create a developer account and a project and app in the X Developer Console.
- [ ] Enable OAuth 2.0 user authentication. App type: Web App, Automated App or bot (a confidential client, authenticated with Basic auth at the token endpoint). Do not choose Native or SPA.
- [ ] Callback URL: `{public-base-url}/oauth/callback/x`.
- [ ] Website URL: required by the form; use the project page.
- [ ] Scopes to request in Ahem: `tweet.read tweet.write users.read media offline.access`.
  - `media` replaces the deprecated alias `media.write`.
  - `offline.access` is the only way to get a refresh token. Access tokens last 2 hours.
- [ ] Save the client id and client secret as environment variables or in a secret manager. Never commit them.
- [ ] Buy credits and set a spending limit in the console (pay per use). Reference prices: Post Create $0.015, Post Create with a URL $0.200, own posts read $0.001 per resource. The Developer Console rate card is authoritative.
- [ ] Open question: check in the console whether media upload calls are billed.
- [ ] Do not use OAuth 1.0a: disabled for new apps and scheduled to retire on 2027-03-31.

**Added on 2026-12-22.** The refresh token lasts about six months and is single use. See [ADR 0008](0008-connecting-accounts.md).

## 2. LinkedIn

### App A: connect and post (required)

Sources: https://learn.microsoft.com/en-us/linkedin/shared/authentication/getting-access and https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow (checked 2026-12-17).

- [ ] Create an app at https://www.linkedin.com/developers/apps. A LinkedIn Page is required to associate the app.
- [ ] Under Products, request "Sign In with LinkedIn using OpenID Connect" and "Share on LinkedIn" (both open, self-serve).
- [ ] Authorized redirect URL: `{public-base-url}/oauth/callback/linkedin`.
- [ ] Scopes to request in Ahem: `openid profile w_member_social`.
- [ ] Do not add Community Management to this app: LinkedIn only offers it to apps with no other products.
- [ ] Access tokens last 60 days and self-serve apps get no refresh token. Put a reminder to reconnect before day 60.
- [ ] Do one live check before building on it: with a throwaway PDF, initialize an upload at `POST https://api.linkedin.com/rest/documents?action=initializeUpload` using this app's token. This answers whether Share on LinkedIn alone can use the versioned documents API.
- [ ] Send `Linkedin-Version: 202611` and `X-Restli-Protocol-Version: 2.0.0` on versioned calls.

### App B: analytics (optional, probably not available to a single developer)

Sources: https://learn.microsoft.com/en-us/linkedin/marketing/getting-access and https://learn.microsoft.com/en-us/linkedin/marketing/community-management-app-review (checked 2026-12-17).

Only proceed if all of these are true. If not, keep LinkedIn metrics as manual entry (#31 and #27).

- [ ] A registered legal organization exists, with legal name, registered address, website and privacy policy.
- [ ] A verified business email address (personal email fails vetting).
- [ ] A LinkedIn Page for that organization whose super admin can verify the app.
- [ ] Create a NEW app (the app name must not contain "LinkedIn" or Microsoft names or logos) and request only Community Management API, Development tier. A rejected request cannot be re-filed on the same app.
- [ ] Authorized redirect URL: the convention gives only one LinkedIn callback, `{public-base-url}/oauth/callback/linkedin`. Ahem must be able to tell which of the two LinkedIn clients a callback belongs to (for example through the OAuth `state`). This is an open design point for #31; if it is not solved there, register a separate URI for this app.
- [ ] Scope to request: `r_member_postAnalytics`.
- [ ] Development tier limits: 500 calls per app per day, 100 per member per day, no `BATCH_GET`, twelve months to build the use case.

## 3. Meta (Instagram)

Sources: https://developers.facebook.com/docs/instagram-platform/overview and https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing (checked 2026-12-17; the pages are served in Portuguese).

- [ ] Instagram account type: Business or Creator (professional). A personal account cannot publish through the API.
- [ ] Wait for #23 before creating the app: the login type is settled there. The default is Instagram Login; Facebook Login for Business (Unified Login) is the fallback if Reels cannot be published reliably with `video_url`.
- [ ] Default, Instagram Login: create a Meta developer app with the Instagram product and "API setup with Instagram Login". No Facebook Page and no business portfolio are needed. Scopes as listed in #23 (to be confirmed there): `instagram_business_basic`, `instagram_business_content_publish`, and `instagram_business_manage_insights` for metrics (#30).
- [ ] Fallback, Facebook Login for Business (Unified Login): create a Meta business portfolio and an app with Facebook Login for Business. Permissions: `instagram_basic` and `instagram_content_publish`. With plain Facebook Login instead of Unified Login, also `pages_read_engagement` and a linked Facebook Page; add `ads_management` or `ads_read` only if the Page role came through Business Manager.
- [ ] Valid OAuth redirect URI: `{public-base-url}/oauth/callback/instagram`.
- [ ] Access level: Standard Access is enough while the app only serves accounts you own or manage. App review and business verification (Advanced Access) are needed only for other people's accounts.
- [ ] Add your Instagram account as a tester or role on the app.
- [ ] Token facts: short-lived token 1 hour, long-lived token 60 days and refreshable before it expires.
- [ ] Open question: whether the test Reel with `is_ai_generated=true` shows the Instagram AI label. Run once on a private test.

**Added on 2026-12-22.** For your own account no login flow has to be implemented: "Se o app atender somente às suas contas profissionais do Instagram ou às contas que você gerencia, não será necessário implementar um fluxo de login." (If the app serves only your own or managed accounts, you do not need to implement a login flow.) Business login is still configured in the dashboard to get the app ID, secret and tokens (https://developers.facebook.com/docs/instagram-platform/overview, checked 2026-12-22, Confirmed). The App Dashboard generates a 60 day token next to the account ("Os tokens de acesso do Painel de Apps são de longa duração e são válidos por 60 dias.", https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/get-started, Confirmed), and the API refreshes a long-lived token with the token alone (https://developers.facebook.com/docs/instagram-platform/reference/refresh_access_token/, Confirmed for long-lived tokens in general). A public media URL is still required. Pasting that token into Ahem is planned in #275; until then use the redirect URI above. See [ADR 0008](0008-connecting-accounts.md).

## 4. Google Cloud (YouTube)

Sources: https://support.google.com/cloud/answer/15549945, https://developers.google.com/identity/protocols/oauth2 and https://developers.google.com/youtube/v3/docs/videos/insert (checked 2026-12-17).

- [ ] Create a Google Cloud project and pick user type Personal when configuring the OAuth consent screen. It can only be chosen at project creation and cannot be changed afterwards. Quick setup: https://support.google.com/cloud/answer/15544987#personal-mode-onboarding.
  - Effect: only the Google Account that created the project can authorize, there is no app verification, no 7 day refresh token expiry and no unverified app screen. Other accounts fail with `client_user_mismatch`.
  - Do NOT use External with publishing status Testing: refresh tokens expire after 7 days.
  - Fallback if the channel is a Brand Account channel that Personal mode rejects (unconfirmed either way): create an External project and set the publishing status to In production, accepting the unverified app screen.
- [ ] Enable YouTube Data API v3.
- [ ] Create an OAuth client of type Web application. Authorized redirect URI: `{public-base-url}/oauth/callback/youtube`.
- [ ] Scopes to request in Ahem: `https://www.googleapis.com/auth/youtube.upload` and `https://www.googleapis.com/auth/youtube.readonly`.
- [ ] Request offline access so a refresh token is issued. Refresh tokens also stop working after 6 months of non use or on revocation.
- [ ] Quota: `videos.insert` allows 100 uploads per day and 100 per minute per project by default; all other methods share 10,000 units per day. No audit is needed to upload public or unlisted videos (since 2026-11-02). The audit is only for requesting more quota.
- [ ] Open question: confirm in a live test that a Brand Account channel can be authorized under Personal mode.

**Added on 2026-12-22.** The Google device flow is not an option (it does not allow `youtube.upload`), and Google may delete an OAuth client that was inactive for six months. See [ADR 0008](0008-connecting-accounts.md).

## Summary of secrets to store

| Variable (suggested) | Source |
|----------------------|--------|
| `X_CLIENT_ID`, `X_CLIENT_SECRET` | X app |
| `LINKEDIN_CLIENT_ID`, `LINKEDIN_CLIENT_SECRET` | LinkedIn app A |
| `LINKEDIN_ANALYTICS_CLIENT_ID`, `LINKEDIN_ANALYTICS_CLIENT_SECRET` | LinkedIn app B (optional) |
| `META_APP_ID`, `META_APP_SECRET` | Meta app |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google OAuth client |

Keep them in the environment or a secret manager. None belong in the repository.
