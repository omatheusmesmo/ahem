---
title: Instagram
description: Meta Developer Portal setup with Instagram Login, public media gateway requirements, container limits, and compliance.
---

Ahem connects to a professional (Business or Creator) Instagram account and publishes approved single images, JPEG carousels and Reels. Meta has two setups that do not need a Facebook Page, and Ahem supports both:

| | API setup with unified login | API setup with Instagram login |
| --- | --- | --- |
| Who has it | Apps created now | Apps that already had it: Meta says new apps cannot set it up |
| Business portfolio | Required | Not needed |
| App credentials | **Meta** app ID and app secret, plus a configuration id | **Instagram** app ID and app secret |
| Permissions | `instagram_basic`, `instagram_content_publish`, `instagram_manage_insights` | `instagram_business_basic`, `instagram_business_content_publish`, `instagram_business_manage_insights` |
| Token | Business Integration System User access token, as long as the configuration says | Instagram User access token, 60 days, renewed by Ahem |
| Graph host | `graph.facebook.com` | `graph.instagram.com` |

Source: [Migrate to the Instagram API with Unified Login](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-instagram-login/migration-guide) (checked 2026-12-24). **API setup with Facebook login** is marked obsolete in the dashboard and Ahem does not support it.

The reference sections were verified against the official Meta / Instagram documentation on 2026-12-17 and 2026-12-19 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md), [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md), and [ADR 0004](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0004-instagram-login-type.md). Unified login was added from the documentation read on 2026-12-24. Its short path (a pasted token) connected a real account through a real Meta app that day; its OAuth path has not been run against one yet. Meta's dashboard changes often: if a label differs, follow the official page.

## TL;DR

For an app created now (unified login), with a professional account:

1. In the Meta App Dashboard, create an app with the use case **Manage messaging and content on Instagram** and give it a business portfolio.
2. Under **Use cases** > **Customize** > **API setup with unified login**, create a configuration that keeps only `instagram_basic`, `instagram_content_publish` and `instagram_manage_insights`.
3. Add your account as **Instagram Tester** and accept the invitation in Instagram.
4. Press **Generate token**, select only one account and copy the token.
5. In Ahem, open **Accounts**, then **Paste a token from the Meta App Dashboard** in the Instagram panel, and press **Connect with the token**.

An app that already has **API setup with Instagram login** follows [its own section](#instagram-login-apps-that-already-have-it).

## Before you start

- A **professional** Instagram account (**Business** or **Creator**). Personal accounts cannot publish through the API. To switch, in the Instagram app open **Settings and activity**, then **Account type and tools**.
- A Meta developer account.
- For unified login: a business portfolio that owns the app and the Instagram account. Every Instagram professional account already has one.
- The `approver` role in Ahem and an authenticator app: saving and connecting need a fresh second factor.
- A **public HTTPS** origin exposing `/public/media/`, which Meta downloads from, set by whoever runs the server as `AHEM_PUBLIC_MEDIA_BASE_URL` (unset, it is `AHEM_PUBLIC_BASE_URL`). See [Public access](/docs/self-hosting/public-access/). Both setups need it.
- For OAuth only: an `https` callback address, `AHEM_PUBLIC_BASE_URL`. Only your browser follows it.

## Unified login (apps created now)

The steps follow [Get started with unified login](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-unified-login/get-started), [Permissions](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-unified-login/permissions) and [Eligibility and troubleshooting](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-unified-login/eligibility-and-troubleshooting) (all checked 2026-12-24).

### Open the setup

1. In the [Meta App Dashboard](https://developers.facebook.com/apps/), create an app with the use case **Manage messaging and content on Instagram**, or open the one you have.
2. Make sure a business portfolio owns the app. Without one the **API setup with unified login** tab does not appear.
3. Go to **Use cases** > **Manage messaging and content on Instagram** > **Customize**, then **API setup with unified login**.

### Create the configuration

1. Press **Create new configuration**. The default one asks for more than Ahem uses.
2. Open its preview, press **Edit permissions**, and keep `instagram_basic`, `instagram_content_publish` and, for metrics, `instagram_manage_insights`. Remove `instagram_manage_comments`, `ads_management` and `ads_read`. Meta always includes `instagram_manage_messages`; Ahem never reads or sends messages.
3. Check the token type and how long it lasts. Choose a token that does not expire if the dashboard offers it: Ahem does not renew this kind of token.
4. Press **Use this configuration**. Its id is the **configuration id** (`config_id`). It is not a secret.

### Short path: generate a token and paste it

This needs no redirect URL and no app secret in Ahem. It does not remove the public media address.

1. In the step **Generate access tokens**, press **Add account** and invite your professional account as an **Instagram Tester**.
2. In Instagram on the web, accept it under **Settings** > **Website permissions** > **Apps and websites** > **Tester Invites**.
3. Press **Generate token**, finish the login and select **only one** Instagram account. Copy the token: it is shown once.
4. In Ahem, open **Accounts**, then **Paste a token from the Meta App Dashboard** in the Instagram panel, paste it and press **Connect with the token**.

Ahem first asks Instagram login whether it knows the token and, when it does not, asks Meta which Instagram account was shared (`/me/assigned_instagram_accounts`). Ahem cannot know when this token ends, so the account shows no expiry date. If it stops working, publishing asks you to reconnect: paste a new one.

### OAuth path

1. Copy the **Redirect URL to register in your developer app** from the Instagram panel of the **Accounts** page. It ends in `/oauth/callback/instagram`.
2. In the step **Configure your app**, enter it under **Redirect URL** and press **Save**.
3. Copy the **Meta app ID** and the **app secret** (**App settings** > **Basic**). These are not the Instagram app ID and secret.
4. In Ahem, save them with the configuration id (see [Give Ahem the credentials](#give-ahem-the-credentials)), then [authorize](#authorize).

The dashboard shows three numbers that look alike, and only two of them go into Ahem:

| Number | Where the dashboard shows it | Field in Ahem |
| --- | --- | --- |
| Meta app ID | **App settings** > **Basic**, and in the address of the dashboard after `/apps/` | **Client id** |
| Configuration ID | Under the name of the configuration, in **API setup with unified login** | **Configuration id** |
| The number next to the Instagram account | The step **Generate access tokens** | None: Ahem finds the account itself |

A token generated in the dashboard is not the app secret. It goes into **Paste a token from the Meta App Dashboard**, and then no app is saved at all.

Ahem builds the login address itself (`https://www.facebook.com/dialog/oauth` with `config_id`), so you do not paste the **Login URL** that the dashboard shows. It exchanges the code at `graph.facebook.com` from the server.

Ahem does not send `appsecret_proof`. If Meta refuses calls for that reason, turn off the requirement of an app secret proof in the advanced app settings.

## Instagram login (apps that already have it)

The steps follow [Create a Meta app for the Instagram API](https://developers.facebook.com/documentation/instagram-platform/create-an-instagram-app) and [Get started](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/get-started) (checked 2026-12-23).

1. In **API setup with Instagram login**, under **Generate access tokens**, add your Instagram account and sign in to it. The account must be public to be added.
2. The app needs `instagram_business_basic`, `instagram_business_content_publish`, and `instagram_business_manage_insights` for metrics.

To **paste a token**, press **Generate token** next to the account, copy it, and paste it in the Instagram panel of the **Accounts** page. The token lasts 60 days. Ahem shows 7 days until it renews it, which it does once the token has been in Ahem for 24 hours, and from then on shows the date Instagram gave.

To use **OAuth**, under **3. Set up Instagram business login** press **Set up**, enter the redirect URL and **Save** (more under **Business login settings** > **OAuth redirect URIs**), then copy the **Instagram App ID** and the **Instagram app secret**. Leave the configuration id empty in Ahem ([Business login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login), checked 2026-12-23).

## Pasting a token from a terminal or over the API

```shell
ahem accounts connect-token instagram --token-file instagram-token.txt
```

Delete the file afterwards. Over the API, `POST /api/v1/accounts/connect/instagram/token` takes `{"token":"..."}` with an `approver` key and the `X-Ahem-Totp` header. The token is stored encrypted and never shown again. Ahem cannot check the publishing permission: a token without it connects and then fails to publish.

## Give Ahem the credentials

The **Instagram** panel of the **Accounts** page needs the `approver` role.

1. In the panel, open **Add your developer app**, fill **Client id** and **Client secret**, and for unified login **Configuration id**, then **Save**. If your last second factor check is older than 15 minutes, Ahem shows **Confirm your identity** first: enter a **Verification code or recovery code**, **Confirm**, then enter the values again, because the form is not kept.
2. Ahem answers **Developer app saved.** The secret is stored encrypted and never shown again. No restart is needed.

The configuration id is what tells Ahem to use unified login. Over the API, `PUT /api/v1/me/network-apps/instagram` takes `clientId`, `clientSecret` and `configurationId`; the CLI takes `ahem me network-apps set instagram --client-id ... --configuration-id ...`. The form checks only that each value has no spaces or special characters inside. Meta checks the values themselves when you authorize.

## Authorize

1. Press **Continue to Instagram authorization** at the top of the page (or **Connect Instagram with your app** in the panel later).
2. With unified login, log in with Instagram or Facebook, choose the business portfolio and **one** Instagram account, and approve. With Instagram login, sign in with the professional account and allow the permissions.
3. Your browser comes back and the account appears in the panel.

Open Ahem at the same address as the redirect URL: the sign-in cookie of another address does not come back with you.

## How long the connection lasts

With unified login, the token lasts as long as the configuration says and Ahem does not renew it: an expiry date from Meta is shown when there is one, and you connect again when it ends. It also stops working when the app is removed from the business portfolio or the Instagram account moves to another portfolio ([Authentication](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-unified-login/authentication), checked 2026-12-24).

With Instagram login, a long-lived token lasts 60 days and Ahem renews it, once it is at least 24 hours old; a token that is not renewed within 60 days expires for good ([Business login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login), checked 2026-12-22). See [When a connection ends](/docs/networks/#when-a-connection-ends).

- Instagram login: the authorization code is exchanged for a short-lived token (1 hour), which Ahem immediately exchanges for a **long-lived token (~60 days)** via `ig_exchange_token`.
- Meta has no separate refresh token. Ahem stores the long-lived token as both access and refresh token and calls `ig_refresh_token` only when the token is at least **24 hours old** and within **7 days of expiry**.
- **28-day unused permission rule**: Meta Platform Terms Sec 7.e.iii allows Meta to suspend or revoke unused permissions after **28 days** of inactivity. `GET /api/v1/accounts/health` reports a reminder hint and your current `content_publishing_limit` quota usage.

## If connecting fails

Before it sends you to Instagram, the Accounts page checks the address of the server and lists what to change in the panel; [Checks before connecting](/docs/networks/#checks-before-connecting) has the rules. If Instagram sends you back without a connection, Ahem shows **Instagram was not connected** with the cause:

| What Ahem says | What to do |
| --- | --- |
| This Instagram account is personal. | Switch it to a professional account (Creator or Business) and connect again. |
| Your developer app is not allowed to do this: its type or its products do not match. | Use a Meta app with the Instagram use case, check which setup it has and the configuration id, add your account to it, and register the redirect URL. |
| The request was declined at Instagram, or the sign-in was cancelled. | Connect again and approve every permission. |
| Instagram refused the callback address. It may differ from the one registered in your developer app, or the authorization code expired. | Register exactly the address the page shows, then connect again. |
| Instagram did not accept the client id and client secret. | Copy both again (unified login uses the Meta app ID and secret, Instagram login the Instagram ones), save them in Ahem and connect again. To change the client id, disconnect the accounts of the app first. |
| The authorization code expired or was already used. | Connect again and do not reload the page that comes back from Instagram. |
| Instagram could not finish the request right now. | Wait a few minutes and connect again. |
| Instagram accepted the sign-in but refused to say which account it is. | Grant every permission and check that the app has access to the account: a role on the Meta app for Instagram login, the business portfolio for unified login. Then connect again. |
| The connection did not finish. | Start it again from the Accounts page, signed in at the address of the redirect URL. Check that the app has that redirect URL. |

If the page of Instagram itself says **Invalid platform app**, before any sign-in, Ahem used Instagram login with an app that is not an Instagram app: the developer app was saved without a configuration id, or with another number as its client id. Remove the app in the Instagram panel, save the Meta app ID, the Meta app secret and the configuration id, and connect again. The sign-in page then opens at `facebook.com`. This one was seen with a real Meta app.

A pasted token that is not accepted shows a message on the Accounts page instead: **Nothing was connected.** It says whether the token was refused, was not pasted alone, or belongs to a personal account. Generate a new token and paste it again. Errors that appear later are in [Common errors and what Ahem shows](#common-errors-and-what-ahem-shows).

## Server app from environment variables

The variables give the server a default app, used by the instance administrator (other users save their own app, unless `AHEM_NETWORKS_INSTAGRAM_SHARED_APP_ENABLED` is on). A change needs a restart, and the Accounts page says when a network is set up this way. An app saved in the web UI takes precedence for its owner.

`AHEM_PUBLIC_BASE_URL` and `AHEM_PUBLIC_MEDIA_BASE_URL` stay variables in both cases.

```dotenv
AHEM_PUBLIC_BASE_URL=https://ahem.example.com
AHEM_NETWORKS_INSTAGRAM_ENABLED=true
AHEM_NETWORKS_INSTAGRAM_CLIENT_ID=<your-instagram-app-id>
AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET=<your-instagram-app-secret>
# Unified login only: the configuration id. The two values above are then the Meta app ID and secret.
# AHEM_NETWORKS_INSTAGRAM_CONFIGURATION_ID=<your-configuration-id>
```

Optional overrides, set in `deploy/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_NETWORKS_INSTAGRAM_CONFIGURATION_ID` | empty | Login configuration of the server app. Set it to connect with unified login. |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | Graph API version segment on both Graph hosts. Recheck Meta's version table before upgrades; `v21.0` expires on 2027-01-21. |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic,instagram_business_content_publish,instagram_business_manage_insights` | Comma-separated scopes of Instagram login. Unified login takes them from the configuration. |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | Whether published Reels also appear in the main feed. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | Thumbnail frame offset in milliseconds, used only when no custom cover is set. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | Delay between container status polls (Meta recommends once per minute for up to 5 minutes). |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | `#RRGGBB` fill color used when flattening transparent PNGs to JPEG. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG encoding quality (0 to 1) for Instagram slide and cover variants. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Conservative per-account daily post cap enforced locally by Ahem. |

## Which setup, and why not Facebook login (ADR 0004)

- **Instagram login** (`graph.instagram.com`): no business portfolio. Ahem passes `enable_fb_login=0` so the consent screen never switches to Facebook Login. Only apps that already had it can use it.
- **Unified login** (`graph.facebook.com`): built on Facebook Login for Business, needs a business portfolio and no Facebook Page.

In both, Reels are submitted with `video_url` served by Ahem's public media gateway; resumable upload to `rupload.facebook.com` is not used.

## Scopes

With Instagram login, the default scopes requested by Ahem (`AHEM_NETWORKS_INSTAGRAM_SCOPES`) are `instagram_business_basic`, `instagram_business_content_publish` and `instagram_business_manage_insights`. With unified login, the configuration holds the permissions: `instagram_basic`, `instagram_content_publish` and `instagram_manage_insights`.

## Public HTTPS media gateway requirement

Meta's servers fetch `image_url`, `video_url`, and `cover_url` over public HTTPS when creating containers. Ahem serves those files from `GET /public/media/{token}/{filename}` using HMAC-SHA256 signed URLs (`AHEM_PUBLIC_MEDIA_SIGNING_KEY`):

- Tokens only work while the publication is in `PUBLISHING` state and still references the asset.
- Default token TTL is `PT15M` (`AHEM_PUBLIC_MEDIA_TTL`). Reel video and cover links use a **25-hour** lifetime to span Meta's 24-hour container window while remaining unreachable once the publication leaves `PUBLISHING`.
- Responses set `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.
- Meta downloads from addresses in other countries. A country block, a bot challenge or a login in front of `/public/media/` makes the post fail while Instagram processes it: see [Let Meta reach the files](/docs/self-hosting/public-access/#let-meta-reach-the-files).
- If `AHEM_NETWORKS_INSTAGRAM_ENABLED=true` and the public media address is not `https`, Ahem logs a warning and reports it on the `Public media gateway` readiness check (readiness stays up so you can fix the URL).
- Images for Instagram must be JPEG. Ahem converts PNG images, slides and Reel covers to JPEG when it publishes them; `POST /api/v1/media/{id}/variants/jpeg` prepares a variant in advance.

See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx configuration.

## What works without review

**Standard Access** (Development mode with your own Business/Creator account added as a tester/role) is enough to publish and read insights for accounts you own or manage. **Advanced Access** (App Review and Business Verification) is only required to serve external third-party accounts, which is outside Ahem's single-maintainer scope.

Suggested use-case description (from ADR 0002):

> Self-hosted single-user publishing and insights tool for my own professional (Business/Creator) Instagram account(s). Operated strictly by me in Standard Access / Development mode: publishes my pre-approved JPEG images, carousels and Reels via temporary signed media URLs (`instagram_content_publish`, `instagram_basic`, or the `instagram_business_*` names with Instagram login) and retrieves insights (`instagram_manage_insights`) for my own published posts. No external users, no scraping, and no engagement automation.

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

Insights are the same as for a carousel (`AHEM_NETWORKS_INSTAGRAM_INSIGHTS_CAROUSEL_METRICS`): `views`, `reach`, `likes`, `comments`, `shares`, `saved`, `total_interactions`, `profile_visits` and `follows`. Meta replaced `impressions` with `views`, so Ahem stores views as impressions, and it asks once more without a metric that Meta rejects. Watch time exists for Reels only. The post counts against the same publishing quota and daily cap as carousels and Reels.

## Duplicate check before publishing

Before `media_publish`, Ahem reads the account's recent media once (`GET /{ig-user-id}/media` with `limit=100`) to see whether an earlier attempt already published this publication. A post with the same caption, dated within 5 minutes of the moment the container was ready, is adopted instead of published twice.

Without such a post, Ahem publishes. The exception is a full page of 100 entries that does not reach back to the start of that window, or that has an entry without a readable timestamp: a matching post could be further back, so the publication is marked `NeedsAttention` and you check the account before retrying. The number of posts on the account does not matter otherwise.

Meta's [IG User Media reference](https://developers.facebook.com/documentation/instagram-platform/instagram-graph-api/reference/ig-user/media), read on 2026-12-21, documents that the edge returns at most the 10,000 most recently created media. It states neither the order of the results nor the maximum `limit`. Ahem does not depend on the order within the page, and assumes that the first page holds the newest media.

## Retrying a failed post

A publication whose media container ended in `ERROR` is marked `Failed` and nothing happens on its own. When you retry it (`ahem pub retry`, the web UI or the API), Ahem checks the publishing quota and creates a new container: for a carousel, all its containers again. It does not ask Instagram about the failed one any more.

The exception is a refusal as suspected spam (error `2207051` in Meta's [error codes](https://developers.facebook.com/docs/instagram-platform/instagram-graph-api/reference/error-codes/), read on 2026-12-24). A retry fails again without sending anything to Instagram.

A publication that failed with `ERROR` on an earlier Ahem version needs two retries: the first one only records that the container failed.

## Compliance rules (ADR 0002)

- **Mandatory human approval**: `AHEM_APPROVAL_REQUIRED=false` never bypasses approval for Instagram. Both `PublicationDispatcher` and `PublicationStepTransactions` enforce `APPROVED` status unconditionally for Instagram.
- **AI disclosure**: when `aiGenerated=true`, Ahem sends `is_ai_generated=true` on container creation (on carousels, only on the parent carousel container, because Meta refuses it on a slide). If Meta rejects the `is_ai_generated` parameter of a Reel or a single image (code `100`), Ahem opens a fallback manual task (`INSTAGRAM_AI_LABEL`). Confirm once with a private test Reel that the Instagram "AI info" label renders as expected.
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
| Code `100` rejecting `is_ai_generated` | Parameter rejected for the account or media type. | Reel or single image: falls back to opening manual task `INSTAGRAM_AI_LABEL`. Carousel: marked `Fatal`. |
| Container `ERROR` with `Instagram never requested the file from Ahem` | Ahem saw no download of the file: something in front of `/public/media/` refused it. | Marked `Fatal`. See [Let Meta reach the files](/docs/self-hosting/public-access/#let-meta-reach-the-files), then retry. |
| Other Graph errors | Invalid media URL, unsupported codec/dimensions, or policy rejection. | Marked `Fatal` (never retried), with Meta's message, its codes and the explanation Meta wrote for the user when there is one. Public media tokens and access tokens are redacted from stored error details. |
