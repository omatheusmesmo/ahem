---
title: LinkedIn
description: Developer app setup, separate Community Management app rules, text, image, document and video publishing, and compliance for LinkedIn.
---

Ahem publishes approved text and image posts, PDF document posts and native MP4 videos to your own LinkedIn member profile using the official versioned Posts, Images, Documents, and Videos APIs.

Facts in this guide were verified against the official LinkedIn / Microsoft Learn documentation on 2026-12-17 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md) and [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md).

## What you need

- A LinkedIn account and a **LinkedIn Page** to associate with the developer app.
- An `https` callback address configured as `AHEM_PUBLIC_BASE_URL`. Only your browser follows it, and a private Tailscale name was accepted in a test on 2026-12-22.
- Only if you want automated post analytics via the Community Management API (App B below): a registered legal organization, verified business email, website, privacy policy, and a LinkedIn Page whose super admin verifies the app.

## Two separate apps (posting vs analytics)

LinkedIn does **not** allow adding the Community Management API to an app that already holds other products. The access request option is grayed out on apps with existing products.

- **App A (posting, required)**: uses self-serve products for connecting your profile and publishing posts.
- **App B (analytics, optional)**: a dedicated second app holding only the Community Management API product. For a solo developer without a registered legal organization, **manual metrics entry is the normal path**.

## Create App A (posting, required)

1. Go to [LinkedIn Developer Apps](https://www.linkedin.com/developers/apps) and create a new app.
2. Do not put "LinkedIn" or "Microsoft" in the app name. Associate the app with your LinkedIn Page.
3. Under **Products**, request both self-serve products:
   - **Sign In with LinkedIn using OpenID Connect**
   - **Share on LinkedIn**
4. Under **Auth**, add this **Authorized redirect URL**:

   ```text
   {AHEM_PUBLIC_BASE_URL}/oauth/callback/linkedin
   ```

   LinkedIn requires an absolute HTTPS URL with no `#` fragment.
5. Do **not** add Community Management to this app.
6. Keep the **Client ID** and **Client Secret** for [Give Ahem the credentials](#give-ahem-the-credentials). Never commit them.

### First-connection check (unconfirmed in official docs)

LinkedIn's Documents and Videos API pages list the `w_member_social` permission without explicitly naming the Share on LinkedIn product, and the older Share on LinkedIn page only documents `/v2/ugcPosts` and `/v2/assets`. Before relying on App A in production, run one live test with a throwaway PDF to verify that your Share on LinkedIn app can call `POST https://api.linkedin.com/rest/documents?action=initializeUpload` and that `urn:li:person:{sub}` (from `/v2/userinfo`) is accepted as the document owner and post author.

## Optional: App B (Community Management API for analytics)

The `r_member_postAnalytics` permission belongs solely to the **Community Management API** product ([Increasing Access](https://learn.microsoft.com/en-us/linkedin/marketing/getting-access), [App Review](https://learn.microsoft.com/en-us/linkedin/marketing/community-management-app-review)). Only apply if all of these apply:

- You have a registered legal organization (legal name, registered address, website, privacy policy).
- You have a verified business email (personal email addresses fail vetting).
- A super admin of the organization's LinkedIn Page can verify the app.

Create a **brand-new** developer app with no other products and request **Community Management API (Development tier)**. Note that a rejected request cannot be resubmitted on the same app.

Development tier limits (confirmed in ADR 0001):

- 500 API calls per app per 24 hours.
- 100 API calls per member per 24 hours.
- No `BATCH_GET` calls and no push notifications for social actions.
- The integration must be completed within 12 months of provisioning.

Standard tier requires a separate request with screen recordings of each use case, test credentials, and a valid privacy policy.

## Scopes

Default scopes requested by Ahem (`AHEM_NETWORKS_LINKEDIN_SCOPES`):

- `openid`
- `profile`
- `w_member_social`

When your organization has been approved for the separate Community Management API app (App B), add `r_member_postAnalytics` to `AHEM_NETWORKS_LINKEDIN_SCOPES` and set `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID` and `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET`. Granted scopes are stored on the account at connect time.

Changing `AHEM_NETWORKS_LINKEDIN_SCOPES` invalidates previously issued tokens and forces you to reconnect.

## Give Ahem the credentials

In the web UI open **Accounts**. The LinkedIn panel shows the redirect URL to register and takes the client id and the client secret. Saving needs the `approver` role and a fresh second factor, and needs no restart. The secret is stored encrypted and never shown again. Then follow **Continue to LinkedIn authorization**. The same is available over the API with `PUT /api/v1/me/network-apps/linkedin`.

The form checks only that each value has no spaces or special characters inside. LinkedIn checks the values themselves when you authorize.

### With environment variables instead

The variables give the server a default app, used by the instance administrator (and by other users only with `AHEM_NETWORKS_LINKEDIN_SHARED_APP_ENABLED`, see [Users](/docs/self-hosting/users/)). A change needs a restart, and the Accounts page says when a network is set up this way. An app saved in the web UI takes precedence for its owner.

An app saved in the web UI never asks for `r_member_postAnalytics`: post analytics need the app of the server.

```dotenv
AHEM_NETWORKS_LINKEDIN_ENABLED=true
AHEM_NETWORKS_LINKEDIN_CLIENT_ID=<your-client-id>
AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET=<your-client-secret>
```

Optional overrides, set in `deploy/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_NETWORKS_LINKEDIN_API_VERSION` | `202611` | `Linkedin-Version` header sent on versioned `/rest/*` calls. Version `202601` sunsets on 2027-01-15. |
| `AHEM_NETWORKS_LINKEDIN_SCOPES` | `openid profile w_member_social` | Space-separated OAuth scopes requested during connect. Add `r_member_postAnalytics` only with an approved Community Management app. |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID` | *(empty)* | Client ID of the separate Community Management API app (App B) for post analytics. |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET` | *(empty)* | Client secret of the separate Community Management API app (App B) for post analytics. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_LINKEDIN` | `5` | Conservative per-account daily post cap enforced locally by Ahem. |

Every versioned call also sends `X-Restli-Protocol-Version: 2.0.0`.

## Post analytics and manual metrics

For most solo maintainers, **manual entry is the primary path for LinkedIn metrics**:

- Without `r_member_postAnalytics` granted on the connected account and the separate App B credentials (`AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID` and `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET`) configured, Ahem returns `Unavailable("LinkedIn analytics permission not granted")` with zero API calls.
- At the 48-hour checkpoint (`AHEM_METRICS_COLLECT_AFTER`), when LinkedIn analytics are unavailable or return HTTP 403 (permission revoked), Ahem automatically opens a manual task titled **Enter LinkedIn numbers** in your agenda and task list (`GET /api/v1/tasks`), linked to the post permalink and listing the exact fields to copy from LinkedIn's post analytics screen (`impressions`, `likes`, `comments`, `reposts`, `saves`, `profileVisits`, `follows`, `linkClicks`, plus `videoViews` and `avgWatchSeconds` for videos).
- Saving manual numbers (`PUT /api/v1/publications/{id}/metrics/manual` or `ahem metrics set`) or collecting API values automatically closes that manual task.

When App B is approved and `r_member_postAnalytics` is granted:

- Ahem queries `GET /rest/memberCreatorPostAnalytics?q=entity&entity=(share:urn%3Ali%3Ashare%3A{id})&queryType={METRIC}&aggregation=TOTAL` (or `entity=(ugc:urn%3Ali%3AugcPost%3A{id})` for `ugcPost` URNs), one request per metric type (`IMPRESSION`, `MEMBERS_REACHED`, `REACTION`, `COMMENT`, `RESHARE`, `POST_SAVE`, `POST_SEND`, `LINK_CLICKS`, `FOLLOWER_GAINED_FROM_CONTENT`, `PROFILE_VIEW_FROM_CONTENT`).
- Reaction, comment, and reshare counts come from near-real-time derived processing and can lag or differ from the LinkedIn UI. Daily impressions are not supported for posts. Member video views and watch time remain empty until confirmed.
- On account disconnect (`DELETE /api/v1/accounts/{id}`), Ahem immediately purges all API-fetched LinkedIn snapshots (ADR 0002, LinkedIn API Terms Sec 4.4-4.5) while keeping `MANUAL` snapshots.

## Publishing

- **Text and image posts** (`LINKEDIN_POST`): see [Text and image posts](#text-and-image-posts).
- **Documents** (`LINKEDIN_DOCUMENT`): initializes upload via `POST /rest/documents?action=initializeUpload`, uploads the PDF to the returned `uploadUrl`, and posts via `POST /rest/posts` with escaped commentary (reserved characters `| { } @ [ ] ( ) < > # \ * _ ~`). Document limits: up to **100 MB** and **300 pages** (PDF, PPT, PPTX, DOC, DOCX; Ahem publishes PDFs).
- **Videos** (`LINKEDIN_VIDEO`): initializes upload via `POST /rest/videos?action=initializeUpload`, streams parts to the returned upload URLs, finalizes with the part `ETag` values, polls until `AVAILABLE`, and creates the post via `POST /rest/posts`. Documented MP4 limits: 3 seconds to 30 minutes, 75 KB to 500 MB (4 MB parts).
- Post IDs are read from the `x-restli-id` response header (`urn:li:share:...` or `urn:li:ugcPost:...`).

## Text and image posts

`LINKEDIN_POST` publishes a commentary of at most 3000 characters with no image, one image or several. It needs the same **Share on LinkedIn** product and `w_member_social` scope as the other formats, so an account that is already connected needs no new consent.

1. For each image, `POST /rest/images?action=initializeUpload`, then a `PUT` of the file, streamed from disk, to the returned `uploadUrl`.
2. `POST /rest/posts`: no `content` for text only, `content.media` for one image, `content.multiImage.images` for several, in the order of the attachments.

The limits below were checked for API version `202611` against LinkedIn's [Images API](https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/images-api?view=li-lms-2026-11), [MultiImage API](https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/multiimage-post-api?view=li-lms-2026-11) and [Posts API](https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/posts-api?view=li-lms-2026-11) on 2026-12-21.

| Property | Limit |
| --- | --- |
| Images | None, one, or 2 to 20. |
| Types | PNG or JPEG. LinkedIn also takes GIF, which Ahem's media store does not accept. |
| Pixels | Fewer than 36,152,320 (width times height). |
| File size | At most 5,000,000 bytes. The API documentation states no size; this is the 5 MB of LinkedIn's help page [Share photos](https://www.linkedin.com/help/linkedin/answer/a527229). |
| Alt text | Optional for each image, at most 1000 characters (LinkedIn allows 4,086 and recommends fewer than 120). |

Set the alt text with `altText` on each media attachment (REST and MCP), on the edit screen of the web UI, or with `ahem pub create --alt-text-file first.txt,second.txt` (one file for each `--media` file, in order). A post with one image also takes the `altText` of the item, so a single `--alt-text-file` works.

In a series kit, the folder suffix is `linkedin-post`. It holds `post.txt` and either no image, one `image.png`, `image.jpg` or `image.jpeg` (alt text in `alt.txt`), or numbered `image-1.png`, `image-2.jpg` and so on, published in numeric order (alt text in `alt-1.txt`, `alt-2.txt`).

**Duplicates and resumed publications.** A member token cannot read posts (`r_member_social` is restricted), so Ahem cannot look for an earlier post before it creates one. If a post creation is interrupted or retried and LinkedIn refuses the new request as duplicate content, Ahem takes the post named in the refusal as the published one. The same refusal on a first attempt fails the publication. LinkedIn's documentation does not describe this refusal, so a resumed publication can still create a second post if LinkedIn does not report the duplicate.

**Request budget.** LinkedIn's [Share on LinkedIn](https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/share-on-linkedin) page sets a limit of 150 requests per member per day (UTC). A post with images uses one registration and one upload for each image and one call for the post, so several posts with many images in a day can reach it. A `429` is retried after the time LinkedIn asks for.

Metrics follow the same path as the other LinkedIn formats: manual entry unless the analytics permission is granted.

## What works without review

Both **Sign In with LinkedIn using OpenID Connect** and **Share on LinkedIn** are open self-serve products under LinkedIn API Terms Sec 1.4 (`< 100,000` lifetime users, `< 100,000` daily calls, not advertising). No vetting is required for App A.

Suggested use-case description (from ADR 0002):

> Ahem is a private, self-hosted personal publishing workspace for my own LinkedIn account (`w_member_social`, `openid`, `profile`). I author my own PDF document posts and native videos locally, explicitly review and approve every post and schedule slot in the UI, and Ahem submits only my approved posts via the official versioned Posts, Documents and Videos APIs. No automated engagement, scraping, third-party onboarding, or unattended bot posting is performed.

## Token lifetime and re-authorization

- Self-serve LinkedIn apps issue access tokens that last **60 days** (`expires_in` 5,184,000 seconds) with **no refresh token**.
- Authorization codes live 30 minutes.
- Ahem models LinkedIn as `reauthOnly` with a 7-day warning window before expiry (`GET /api/v1/accounts/health`). Reconnect before day 60; if you are logged in to `linkedin.com` and the previous token has not expired, LinkedIn skips the consent screen.
- Requesting a different scope than before invalidates earlier access tokens.

## Rate limits and daily caps

- Daily application and per-member quotas reset at **midnight UTC** ([Rate Limiting](https://learn.microsoft.com/en-us/linkedin/shared/api-guide/concepts/rate-limits)).
- LinkedIn does not publish global static per-endpoint numbers. Check your app's **Analytics** tab in the Developer Portal after creation. Developer Admins receive an email warning at **75%** of daily quota.
- Ahem enforces a conservative default cap of **5 posts per day** per LinkedIn account (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_LINKEDIN`).

## Compliance rules (ADR 0002)

- **Mandatory human approval**: LinkedIn API Terms Sec 1.4 allows self-serve publishing tools while Sec 3.1.26 and User Agreement Sec 8.2 forbid unattended automated posting bots. To satisfy both, **setting `AHEM_APPROVAL_REQUIRED=false` never bypasses approval for LinkedIn**. Both `PublicationDispatcher` and `PublicationStepTransactions` enforce `APPROVED` status unconditionally for LinkedIn.
- **No engagement automation**: no automated likes, comments, reshares, invites, or engagement pods.
- **Profile data refresh**: LinkedIn API Terms Sec 4.3 restricts refreshing `userinfo` to active user sessions, not unattended background cron jobs.
- **Disconnect purge**: `DELETE /api/v1/accounts/{id}` immediately deletes stored LinkedIn tokens, profile data, and API-fetched metrics snapshots (while keeping `MANUAL` snapshots).
- **AI and sponsorship disclosure**: LinkedIn's Posts API has no confirmed AI-disclosure boolean field. If a post depicts synthetic/manipulated media or is sponsored, include a clear disclosure in the post text.
- **Security incidents**: LinkedIn API Terms Sec 7.1.d requires reporting any security incident affecting LinkedIn data within **24 hours** to `security@linkedin.com`.
- **Branding**: do not include "LinkedIn" or "Microsoft" in your app name or external branding without prior written approval.

## Common errors and what Ahem shows

| HTTP / error | Cause | Ahem behavior |
| --- | --- | --- |
| `401` | Token expired (60 days), revoked, or invalidated by a scope change. | Marked `NeedsAttention` (`LinkedIn access token is not valid; reconnect the account`). |
| `429` or `5xx` | Daily/member rate limit hit or transient server error. | `Retryable`, honoring `retry-after` (seconds or timestamp), falling back to 1 minute. |
| `400` or `422` | Invalid commentary, media format, URN mismatch, duplicate content, or API version issue. | Marked `Fatal` with LinkedIn's `message` or `errorDetail` (see [Text and image posts](#text-and-image-posts) for a resumed publication). |
| Other `4xx` | Missing product permission (for example calling `/rest/documents` without access) or policy rejection. | Marked `Fatal` (never retried). |
