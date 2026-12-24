# ADR 0001: Platform capabilities for the network adapters

- Status: Accepted
- Date: 2026-12-17 (every source below was read on this date)
- Issue: #2 (research spike, no production code)
- Companion file: [0001-developer-apps-checklist.md](0001-developer-apps-checklist.md)

## Context

Four network adapters (#18 X, #19 LinkedIn, #25 Instagram, #26 YouTube) and one metrics adapter (#31 LinkedIn analytics) were planned on facts that had not been confirmed. This ADR records what the official documentation says on 2026-12-17, what could not be confirmed, and the consequence for Ahem.

## How to read this document

- "Confirmed" means the statement is on an official page that was fetched and read on 2026-12-17. The URL is given next to it.
- "Unconfirmed" means no official page that was read states it. The line says what was tried.
- Meta pages were served in Portuguese by the documentation site (a `?locale=en_US` parameter was tried and ignored). Quotes of Meta pages are translated by the author of this ADR; parameter and endpoint names are verbatim.
- Official pages that were last updated long before today are flagged with their "last updated" date, because a stale page is weaker evidence than a recent one.
- No third-party blog was used as evidence. A web search summary was used once to find the right official URLs and none of its claims are cited here.

## Summary of answers

| # | Question | Answer | Status |
|---|----------|--------|--------|
| 1 | Instagram AI label via API | Yes: `is_ai_generated=true` on container creation | Confirmed (not demonstrated on a REELS example, see Q1) |
| 2 | LinkedIn member post analytics | Only through the Community Management API, limited to registered legal organizations, on a separate app | Confirmed (path); single-developer eligibility unconfirmed |
| 3a | YouTube unaudited uploads locked to private | No longer true since 2026-11-02 | Confirmed (premise reversed) |
| 3b | `containsSyntheticMedia` on `videos.insert` | Yes (not returned by `videos.list`) | Confirmed |
| 3c | `publishAt` with `private` | Yes, only for never-published videos | Confirmed |
| 3d | `videos.insert` quota, 7 day refresh tokens | 1 unit from its own bucket of 100 uploads per day; 7 days applies to External + Testing only | Confirmed |
| 4 | X media endpoints, scopes, prices | Endpoints confirmed; scope is now `media` (`media.write` is a deprecated alias); $0.015 and $0.200 | Confirmed; media upload billing unconfirmed |
| 5 | LinkedIn posting with `w_member_social` | Documented for person owners; 60 day tokens; no refresh token for self-serve apps | Confirmed at permission level; live call on `/rest/documents` with only Share on LinkedIn unconfirmed |

## Q1. Can the Instagram API mark a Reel as AI generated?

**Answer: yes.** Set `is_ai_generated=true` when creating the media container (`POST /{ig-user-id}/media`). The label is therefore not a manual step for Reels, and the manual task in #27 becomes a fallback only.

Evidence:

| Claim | Source | Checked |
|-------|--------|---------|
| Section "AI content" (Conteudo de IA): to self-disclose AI use in the media, set `is_ai_generated` to `true` when creating a media container. On carousels only the carousel container carries it; setting it on carousel children is an error. Available for the Instagram API with Facebook Login and with Instagram Login. | https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing (updated 2026-10-20) | 2026-12-17 |
| Parameter table for `POST /{ig-user-id}/media`: `is_ai_generated`, optional, "to disclose AI use in the post", not available for carousel children. | https://developers.facebook.com/docs/instagram-platform/instagram-graph-api/reference/ig-user/media (updated 2026-09-28) | 2026-12-17 |
| The same table lists `media_type=REELS`, `upload_type=resumable`, `share_to_feed`, `cover_url`, `thumb_offset` as Reels parameters. | same reference page | 2026-12-17 |

Gaps, all unconfirmed:

- The only worked example for `is_ai_generated` uses `image_url`. The reference lists it as a general container parameter and does not exclude Reels, so it is expected to work on `media_type=REELS`, but no page shows it. One live test on a private test Reel is needed before relying on it.
- The pages call it a "self-disclosure of AI use". They do not say that it produces the same "AI info" label shown by the Instagram app. This also needs a live check.
- What the API returns for an account that is not allowed to use the field was not found. Tried: both pages above, the error codes link was not followed.

Consequence for Ahem:

- #25: send `is_ai_generated=true` when the publication is flagged `aiGenerated`. Keep the manual task from #27 only when the container call rejects the parameter.
- The login type matters for the Reel upload, see "Instagram login type" under Q1 notes below.

Q1 notes, Instagram login type (relevant to #25, confirmed):

- The content publishing guide says `upload_type=resumable` is "only for apps that implemented Facebook Login for Business". The rupload host `rupload.facebook.com` is listed for the Facebook Login family. Source: https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/content-publishing, checked 2026-12-17.
- The platform overview says Unified Login authorizes through Facebook Login for Business, needs a business portfolio and no Facebook Page; Instagram Login needs neither; Facebook Login needs a linked Facebook Page. Source: https://developers.facebook.com/docs/instagram-platform/overview (updated 2026-10-29), checked 2026-12-17.
- Standard Access is enough when the app only serves accounts the developer owns or manages; Advanced Access (app review and business verification) is needed for other accounts. Same overview page.
- Reel specs: MP4 or MOV, H.264 or HEVC, AAC up to 48 kHz, 23 to 60 fps, at most 1,920 pixels wide, duration 3 seconds to 15 minutes, size up to 300 MB, cover JPEG up to 8 MB. Source: the reference page above.
- Containers expire after 24 hours, an account can create 400 containers per 24 hours, and the API allows 100 posts per account per 24 hours. Meta recommends polling the container status once per minute for at most 5 minutes. Sources: the reference page and the content publishing guide.
- Long-lived tokens last 60 days and can be refreshed before expiry. Source: the overview page.

## Q2. LinkedIn member post analytics (`r_member_postAnalytics`)

**Answer: the permission belongs only to the Community Management API product. That product is limited to registered legal organizations for commercial use and must live on its own app. For a single developer without a registered organization, plan for manual entry as the main path (#31 already supports this).**

Evidence:

| Claim | Source | Checked |
|-------|--------|---------|
| `r_member_postAnalytics` ("retrieve analytics for your posts, including impressions, reactions, comments, and shares") is accessible only through the Community Management API product. | https://learn.microsoft.com/en-us/linkedin/marketing/getting-access (page titled Increasing Access, updated 2026-10-19) | 2026-12-17 |
| The same product also grants `w_member_social`, `r_member_profileAnalytics`, `r_basicprofile` and organization permissions. | same page | 2026-12-17 |
| "At this time, our Community Management APIs are only available to registered legal organizations for commercial use cases only." Required: verified business email (personal email fails vetting), legal name, registered address, website, privacy policy, and a LinkedIn Page whose super admin verified the app. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management-app-review (updated 2026-02-11) | 2026-12-17 |
| Application path: create an app, add the Community Management API product under Products, complete the access request form. A rejected request cannot be re-submitted with the same app; a new app is needed. | same page, and https://developer.linkedin.com/product-catalog/marketing/community-management-api | 2026-12-17 |
| Development tier limits: 500 API calls per app per 24 hours, 100 per member per 24 hours, no `BATCH_GET` calls, no push notifications for social actions. The integration must be completed within twelve months of provisioning. | https://learn.microsoft.com/en-us/linkedin/marketing/getting-access | 2026-12-17 |
| Standard tier needs a separate request with a screen recording of each use case, test credentials and a valid privacy policy. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management-app-review | 2026-12-17 |
| FAQ: the access request option is grayed out for apps that already have other products; request Community Management API Development tier only with new developer apps that have no other API products. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/community-management-overview (updated 2026-05-15) | 2026-12-17 |
| Member analytics endpoint: `GET https://api.linkedin.com/rest/memberCreatorPostAnalytics?q=entity&entity=(share:urn%3Ali%3Ashare%3A{id})&queryType={METRIC}&aggregation=TOTAL`, headers `Linkedin-Version` and `X-Restli-Protocol-Version: 2.0.0`. A `ugcPost` URN uses `entity=(ugc:urn%3Ali%3AugcPost%3A{id})`. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/members/post-statistics (updated 2026-12-16) | 2026-12-17 |
| `queryType` values: `IMPRESSION`, `MEMBERS_REACHED`, `RESHARE`, `REACTION`, `COMMENT`, and in the newer schema also `POST_SAVE`, `POST_SEND`, `LINK_CLICKS`, `PREMIUM_CTA_CLICKS`, `FOLLOWER_GAINED_FROM_CONTENT`, `PROFILE_VIEW_FROM_CONTENT`. One metric per request. `DAILY` is not supported for `MEMBERS_REACHED` and, for posts, daily impressions are not supported. | same page | 2026-12-17 |
| Reaction, comment and reshare counts come from near-real-time derived processing and can lag or exceed the LinkedIn UI. Exact totals need the Reactions or Social Metadata API, which need other permissions. | same page | 2026-12-17 |
| The overview lists member video analytics (watch time, video views, viewers) under Member Analytics. | community-management-overview page above | 2026-12-17 |
| Latest marketing API version is 202611; version 202601 is sunset on 2027-01-15. | https://learn.microsoft.com/en-us/linkedin/marketing/versioning (updated 2026-11-16) | 2026-12-17 |

Unconfirmed:

- "Exists for API versions 202506 and later" (premise in the issue): none of the pages read states a minimum version for `memberCreatorPostAnalytics`. Tried: post-statistics page, getting-access page, overview page.
- Whether a one person company without a registered legal organization can pass the vetting: the pages require a registered legal organization, a business email and a verified Page. No page describes an individual exception. Treat as not available until LinkedIn answers a real request.
- Whether "Sign In with LinkedIn using OpenID Connect" can be added to an app that holds Community Management: the FAQ says the access request is only offered to apps without other products, and does not say what can be added afterwards. Tried: overview FAQ, migration guide, app-review page.
- The endpoint and parameters for member video views and watch time: the overview names the capability but the page for it was not read.

Consequence for Ahem:

- #31: build as specified (scopes configurable, `Unavailable` without the scope, manual entry as the main path). Use a separate app for analytics, see the checklist. Do not promise analytics for LinkedIn in the product documentation.
- The Development tier call budget (500 per app per day) is far above the need of one post per day with five metric requests.
- The member token used for analytics must come from the Community Management app. Whether that token can read analytics of posts created by the other app was not found in the docs and is unconfirmed.

## Q3. YouTube

### 3a. Is an unaudited API project locked to private?

**Answer: no. The rule was removed on 2026-11-02.** The premise in #2, #26 and #36 is out of date.

| Claim | Source | Checked |
|-------|--------|---------|
| "November 2, 2026: Videos uploaded through the videos.insert method from unverified API projects are no longer restricted to private viewing mode. This change reverses the policy announced on July 28, 2020." Without `status.privacyStatus` the default is `public`; some uploads can default to `private` from creator account settings. | https://developers.google.com/youtube/v3/revision_history | 2026-12-17 |
| "Videos uploaded with the videos.insert method from unverified API projects aren't restricted to private viewing mode, so you don't need an audit to upload public or unlisted videos within your default quota." | https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits | 2026-12-17 |
| Same statement in the upload guide ("You don't need an API Compliance Audit to upload public or unlisted videos") and in the `status.privacyStatus` field description. | https://developers.google.com/youtube/v3/guides/uploading_a_video and https://developers.google.com/youtube/v3/docs/videos | 2026-12-17 |
| The audit is now for quota extension: "If you would like to request additional quota beyond the default allocation, you must first complete an audit". Entry point is the "YouTube API Services - Audit and Quota Extension Form". | quota_and_compliance_audits page above | 2026-12-17 |

Unconfirmed: what the audit form asks for. The form URL (https://support.google.com/youtube/contact/yt_api_form) returned only a generic "Contact us / Email case" shell without the questions. Tried: fetch of that URL and of the audit guide. The Developer Policies guide linked from the audit page was not read. It is not needed for Ahem because the default quota is enough (see 3d).

Consequence for Ahem: remove audit lock detection as a hard failure in #26. Keep a neutral post-upload check that the privacy status matches what was requested, because account settings can still make an upload private. #36 must not describe an audit as a prerequisite for public uploads.

### 3b. `status.containsSyntheticMedia` on `videos.insert`

**Answer: yes.**

| Claim | Source | Checked |
|-------|--------|---------|
| Released 2024-10-30. "This property can be set when calling the videos.insert or videos.update methods." | https://developers.google.com/youtube/v3/revision_history | 2026-12-17 |
| Field description: allows the channel owner to disclose realistic Altered or Synthetic content; "echoed in write responses, not returned by videos.list". | https://developers.google.com/youtube/v3/docs/videos | 2026-12-17 |
| `status` is a writable part of `videos.insert`. | https://developers.google.com/youtube/v3/docs/videos/insert | 2026-12-17 |

Consequence: #26 sends it when the publication is flagged `aiGenerated`. The verify step cannot read it back with `videos.list`, so the test must assert the request body only. YouTube defines the flag as realistic altered or synthetic content (a real person made to say something they did not, altered real events, realistic scenes that did not happen). An AI narrator over screen content may not qualify, so the default of `true` for every video format should be a maintainer decision, not an automatic one. Whether a given video needs the disclosure is a policy question that this spike does not answer.

### 3c. `status.publishAt` with `privacyStatus=private`

**Answer: yes.** "It can be set only if the video's privacy status is `private` and the video has never been published." Scheduling a time in the past publishes immediately. Source: https://developers.google.com/youtube/v3/docs/videos, checked 2026-12-17. Whether `publishAt` may be sent in the `videos.insert` body (rather than only `videos.update`) is not stated separately; `status` is a writable part of insert, and the field description does not restrict it to update, so it is expected to work. Mark: confirmed for the field, insert-time use not shown in an official example.

Consequence: `upload-ahead=true` in #26 is valid as designed.

### 3d. `videos.insert` quota and the 7 day refresh token

**Quota: confirmed, and changed.**

| Claim | Source | Checked |
|-------|--------|---------|
| `videos.insert` costs 1 unit per call in its own bucket; default 100 uploads per day and 100 per minute per project. All other methods share 10,000 units per day. Quota resets at midnight Pacific time. | https://developers.google.com/youtube/v3/docs/videos/insert and https://developers.google.com/youtube/v3/determine_quota_cost | 2026-12-17 |
| History: 2025-12-04 the upload cost went from about 1,600 to about 100 units; 2026-06-01 `videos.insert` and `search.list` moved to their own granular buckets. | https://developers.google.com/youtube/v3/revision_history | 2026-12-17 |
| `thumbnails.set` costs 50 units, accepts up to 50 MB (was 2 MB since 2026-09-14) and supports Shorts thumbnails after processing (2026-11-03). `videos.list` costs 1, `channels.list` costs 1. | determine_quota_cost and revision_history | 2026-12-17 |
| Maximum upload size 256 GiB; upload URI `https://youtube.googleapis.com/upload/youtube/v3/videos`. | videos/insert page | 2026-12-17 |
| `snippet.title`: at most 100 characters, no `<` or `>`. `snippet.description`: at most 5,000 characters (not bytes). Chapters are plain timestamps starting at `00:00`. | https://developers.google.com/youtube/v3/docs/videos | 2026-12-17 |
| From 2026-11-16 `paidProductPlacementDetails.hasPaidProductPlacement` no longer defaults to `false`; an upload that omits it is not declared free of paid placement. | revision_history | 2026-12-17 |

**Seven day refresh token: confirmed for External + Testing.**

| Claim | Source | Checked |
|-------|--------|---------|
| "A Google Cloud Platform project with an OAuth consent screen configured for an external user type and a publishing status of 'Testing' is issued a refresh token expiring in 7 days", unless the scopes are only name, email and profile. | https://developers.google.com/identity/protocols/oauth2 (section Refresh token expiration) | 2026-12-17 |
| Testing: up to 100 test users, authorizations expire seven days after consent, including offline refresh tokens. Production: available to any Google Account, subject to verification and the unverified app screen; the user cap of 100 new users applies when sensitive scopes are unverified. | https://support.google.com/cloud/answer/15549945 | 2026-12-17 |
| **New option, user type Personal:** limits authorization to the single Google Account that created the app; no OAuth app verification, no user cap, no 7 day test token expiration, no unverified app screen. It is a one time selection at project creation and cannot be changed afterwards. Other accounts fail with `client_user_mismatch`. | https://support.google.com/cloud/answer/15549945 | 2026-12-17 |
| Refresh tokens also stop working after 6 months of non use, on revocation, and past 100 refresh tokens per account per client ID. | https://developers.google.com/identity/protocols/oauth2 | 2026-12-17 |

Unconfirmed: whether a channel owned through a Brand Account can be authorized under Personal mode (the page mentions Brand Accounts only for Testing). Whether Personal mode can be used with `youtube.upload` and `youtube.readonly` is implied (no scope restriction is listed) but not stated for these scopes. A live test during setup answers both. Tried: the audience page and the OAuth overview.

Consequence for Ahem:

- #26: `invalid_grant` handling stays, with the hint adapted: the cause is a Testing consent screen (7 days), a revoked grant, or 6 months of inactivity.
- Recommended Google setup for a single maintainer: a Personal mode project (see checklist). If the channel turns out to be a Brand Account channel that Personal mode rejects, publish the External app to Production (accepting the unverified app screen, 100 user cap) instead of staying in Testing.
- Default upload capacity (100 per day) is far above the need.

**Added on 2026-12-22.** The Google device flow is not an option for Ahem: it does not allow `youtube.upload`. "The OAuth 2.0 flow for devices is supported only for the following scopes:", and the YouTube list is only `youtube` and `youtube.readonly` (https://developers.google.com/identity/protocols/oauth2/limited-input-device, checked 2026-12-22, Confirmed). See [ADR 0008](0008-connecting-accounts.md).

## Q4. X

**Answer: endpoints confirmed; the scope name changed; prices confirmed.**

| Claim | Source | Checked |
|-------|--------|---------|
| Chunked upload v2: INIT `POST /2/media/upload/initialize` (JSON body with `media_type`, `total_bytes`, `media_category`); APPEND `POST /2/media/upload/{id}/append` (multipart `segment_index` and `media`, up to 8 MB per segment, 4 MB if sent as JSON, up to 10,000 segments); FINALIZE `POST /2/media/upload/{id}/finalize`; STATUS `GET /2/media/upload?command=STATUS&media_id={id}`. The old `command=INIT|APPEND|FINALIZE` form on `POST /2/media/upload` is the previous protocol and must not be used. | https://docs.x.com/x-api/media/quickstart/media-upload-chunked | 2026-12-17 |
| Initialize response: `data.id`, `data.media_key`, `data.expires_after_secs` (86400). Finalize and the status call return `data.processing_info` (`state`, `check_after_secs`) when processing is needed, inside `data` and not beside it: the media can go on a post only when the state is `succeeded`. States: `pending`, `in_progress`, `succeeded`, `failed`. | [Finalize media upload](https://docs.x.com/x-api/media/finalize-media-upload), [Get media upload status](https://docs.x.com/x-api/media/get-media-upload-status) | 2026-12-24 |
| Categories: `tweet_image` (5 MB), `tweet_video`, `tweet_gif`. `tweet_video` limit is 20 minutes and 512 MB, and 6 hours and 16 GB for X Premium. The limit follows the posting user, not the API plan, and is re-checked on `POST /2/tweets` with a 403 `This user is not allowed to post a video longer than N minutes`. A Post takes up to 20 photos, 1 GIF or 1 video. | https://docs.x.com/x-api/media/introduction and https://docs.x.com/x-api/posts/create-post | 2026-12-17 |
| Initialize scope listed as `media`. The scope table says `media` "replaces deprecated alias `media.write`; existing `media.write` tokens continue to work". Other scopes: `tweet.read`, `tweet.write`, `users.read`, `offline.access`. | https://docs.x.com/x-api/media/initialize-media-upload and https://docs.x.com/fundamentals/authentication/oauth-2-0/authorization-code | 2026-12-17 |
| OAuth 2.0 with PKCE: authorize `https://x.com/i/oauth2/authorize`, token `https://api.x.com/2/oauth2/token`. Access token lasts two hours; a refresh token is issued only with `offline.access`. The authorization code expires after 30 seconds. Callback URL needs exact match. Confidential clients (Web App, Automated App or bot) send `Authorization: Basic`. | https://docs.x.com/fundamentals/authentication/oauth-2-0/authorization-code and .../user-access-token | 2026-12-17 |
| Pricing is pay per usage, credit based. `Post: Create` $0.015 per request; `Post: Create (with URL)` $0.200 per request; `Media Metadata` $0.005 per request; `Post: Read` $0.005 per resource; reading your own posts through the owned reads list (for example `GET /2/users/{id}/tweets`) costs $0.001 per resource. Prices "are subject to change" and the Developer Console is authoritative. | https://docs.x.com/x-api/getting-started/pricing | 2026-12-17 |
| `POST /2/tweets` accepts `reply`, `media`, a `made_with_ai` boolean ("disclose that the tweet contains AI-generated media") and an optional `Idempotency-Key` header: best effort deduplication for 24 hours, "when enabled for the calling app". | https://docs.x.com/x-api/posts/create-post | 2026-12-17 |
| Errors: credits depleted is `402 Payment Required` with type `.../credits-depleted`; `.../usage-capped` is a `429` for a monthly cap; plain rate limits are `429`; prefer the `retry-after` header and fall back to `x-rate-limit-reset`. | https://docs.x.com/x-api/fundamentals/response-codes-and-errors | 2026-12-17 |

Unconfirmed:

- Whether media upload calls are billed. The pricing page lists no upload endpoint and lists `Media Metadata` at $0.005; nothing states what an upload costs. Tried: pricing page, media introduction. Check the Developer Console rate card.
- "Refresh tokens rotate on every use" (#18): the refresh section does not say so. Treat rotation as possible and persist whatever the token endpoint returns (that is safe either way).
- The text of the duplicate content 403: the error page lists no duplicate type. Tried: response-codes-and-errors.
- Whether URLs count as 23 characters: not found on the pages read; the create post page says "at most 280 characters unless the account has X Premium". Tried: create-post, media introduction.
- The endpoint pages for media best practices (codec and frame rate limits) returned 404 at the guessed URL. The media introduction links to them.

Consequence for Ahem:

- #18: request scopes `tweet.read tweet.write users.read media offline.access`. Insufficient credits is 402, not 403.
- Cost accounting defaults of $0.015 and $0.20 are correct. A thread (post, image reply, link reply) costs about $0.015 + $0.015 + $0.200 = $0.23 plus unconfirmed media costs. The link reply is by far the expensive item; this is a product decision for the maintainer (put the link in the profile or in an image instead).
- Videos over 20 minutes or 512 MB need X Premium on the posting account; Ahem videos are short, so this does not bind.

**Added on 2026-12-22.** X refresh tokens are single use and last about six months: "Access token: 2 hours. Refresh token: about 6 months, single-use" (https://docs.x.com/fundamentals/authentication/oauth-2-0/oauth-1-0a-token-exchange, checked 2026-12-22, Confirmed). This settles the rotation question that was open above. Whether each rotation restarts the six months is Unconfirmed. Two refreshes of one account must not run in parallel (#278). See [ADR 0008](0008-connecting-accounts.md).

## Q5. LinkedIn posting with `w_member_social`

**Answer: documented at the permission level for documents and videos owned by a person URN. Access tokens last 60 days. A self-serve app gets no refresh token.**

| Claim | Source | Checked |
|-------|--------|---------|
| "Share on LinkedIn" and "Sign In with LinkedIn using OpenID Connect" are open products added by self service in the Developer Portal and grant `w_member_social` and `profile` / `email`. | https://learn.microsoft.com/en-us/linkedin/shared/authentication/getting-access (updated 2025-06-26) | 2026-12-17 |
| Documents API lists `w_member_social` ("Post, comment, and like posts on behalf of authenticated member"). For person URN owners "the caller must match the document owner". `initializeUploadRequest.owner` may be a person URN. Limit: 100 MB and 300 pages; PPT, PPTX, DOC, DOCX, PDF. Upload is `POST /rest/documents?action=initializeUpload`, then an HTTP upload to the returned `uploadUrl` with a bearer token, then `POST /rest/posts` with `content.media` `{title, id}`; the post id is the `x-restli-id` response header (a `urn:li:share:` or `urn:li:ugcPost:` URN). | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/documents-api (updated 2026-06-24) | 2026-12-17 |
| Videos API lists `w_member_social`; for member URN owners the caller must match the video owner; MP4, 3 seconds to 30 minutes, 75 KB to 500 MB; initialize, PUT parts of 4 MB, finalize with the part ETags. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/videos-api | 2026-12-17 |
| Posts API lists `w_member_social` for posting; `r_member_social` is "restricted" and "available to approved users only"; the overview says `r_member_social` is closed and not accepting requests. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/posts-api and the community-management-overview page | 2026-12-17 |
| Every call needs `Linkedin-Version: YYYYMM` and `X-Restli-Protocol-Version: 2.0.0`. The latest version is 202611. | https://learn.microsoft.com/en-us/linkedin/marketing/versioning | 2026-12-17 |
| Access tokens last 60 days (`expires_in` 5184000). The authorization code lives 30 minutes. Refresh by repeating the authorization flow, which skips the consent screen when the member is still logged in to linkedin.com and the current token has not expired. | https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow (updated 2025-11-17) | 2026-12-17 |
| "Programmatic refresh tokens are available for a limited set of partners", and "LinkedIn supports programmatic refresh tokens for all approved Marketing Developer Platform (MDP) partners". With them, access tokens last 60 days and refresh tokens 365 days. A self-serve Share on LinkedIn app is neither. | the authorization-code-flow page and https://learn.microsoft.com/en-us/linkedin/shared/authentication/programmatic-refresh-tokens (updated 2025-05-31) | 2026-12-17 |
| Requesting a different scope than before invalidates earlier access tokens. | authorization-code-flow page | 2026-12-17 |
| `GET https://api.linkedin.com/v2/userinfo` returns `sub`, `name`, `picture`, with scopes `openid profile`. | https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/sign-in-with-linkedin-v2 (updated 2025-02-05) | 2026-12-17 |
| Little text format: reserved characters are `\| { } @ [ ] ( ) < > # \ * _ ~` and must be escaped with a backslash. | https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/little-text-format (updated 2025-10-16) | 2026-12-17 |

Unconfirmed:

- Whether an app that holds only "Share on LinkedIn" (not Community Management) can call the versioned `/rest/documents` and `/rest/videos` endpoints. The Share on LinkedIn page (updated 2025-02-05) documents only the older `/v2/ugcPosts` and `/v2/assets` path and never mentions documents. The Documents and Videos pages are under the Community Management section and list `w_member_social` without naming a product. The permission level is consistent with the answer "yes", but no page states it. One live call with a Share on LinkedIn only app settles this.
- That `urn:li:person:{sub}` is valid: the OIDC discovery document declares `subject_types_supported: ["pairwise"]`, and the Share page only says to see the OIDC page for the person URN. The URN format with `sub` is plausible but not stated. Test with a real token.
- The permalink format `https://www.linkedin.com/feed/update/{urn}`: not found in the pages read. Confirmed on 2026-12-22 (#295): the [Posts API](https://learn.microsoft.com/en-us/linkedin/marketing/community-management/shares/posts-api?view=li-lms-2026-11) page documents `https://www.linkedin.com/feed/update/urn:li:ugcPost:<id>/` as the way to view a published post.
- Daily limits for posting: the Share on LinkedIn page lists 150 requests per member and 100,000 per application per day, but that page is old; no current figure for `/rest/posts` was read.

Consequence for Ahem:

- #19: model re-authorization every 60 days. Use a refresh token when the token response contains one (partner apps), otherwise report `reauthRequiredBy`.
- The LinkedIn approach for documents depends on the single live check above. Plan the first connection as a test with a throwaway PDF.

## Instagram API with Unified Login (added 2026-12-24)

Read on 2026-12-24, all under `https://developers.facebook.com/documentation/instagram-platform/`.

| Claim | Source |
|-------|--------|
| New apps cannot set up the Instagram API with Instagram Login. Existing integrations keep working and there is no end date. | `instagram-api-with-instagram-login/migration-guide` |
| Unified Login needs a business portfolio that owns the app, no Facebook Page, and is built on Facebook Login for Business. | `instagram-api-with-unified-login/get-started` |
| Login: `https://www.facebook.com/dialog/oauth` with `client_id` (Meta app ID), `config_id`, `redirect_uri`, `response_type=code`. | same page |
| Code exchange: `GET https://graph.facebook.com/v27.0/oauth/access_token` with the Meta app ID and secret. The result is a Business Integration System User access token. | `instagram-api-with-unified-login/authentication` |
| Its expiry depends on the configuration. Refresh is the Business Integration System User token API, which needs `business_management` and `appsecret_proof`. | same page; `documentation/facebook-login/facebook-login-for-business` |
| `GET /me/assigned_instagram_accounts` lists the shared accounts. The id equals the `user_id` of Instagram Login. | `get-started` and the migration guide |
| Publishing and insights use the same paths on `graph.facebook.com`, with `instagram_basic`, `instagram_content_publish` and `instagram_manage_insights`. | `content-publishing`, `insights` |
| The dashboard generates a token for an account added as Instagram Tester. | `get-started`, step 2 |

Not confirmed: a live connection with a real app; the lifetime a dashboard token has; whether the code exchange of the redirect dialog needs `redirect_uri` (the Unified Login page omits it, the manual login flow page requires it, Ahem sends it).

Consequence for Ahem: a developer app with a configuration id uses Unified Login. Ahem does not renew that token and asks the user to reconnect when it ends.

## Decisions

1. Use `is_ai_generated=true` for Instagram Reels and `containsSyntheticMedia` for YouTube when the publication is flagged `aiGenerated`; keep manual tasks (#27) only as a fallback. The flag is an explicit parameter of each publication, `false` by default, and it is never inferred from the network or the format (maintainer decision, 2026-12-17).
2. Instagram uses Instagram Login and publishes Reels with `video_url` through the public media gateway (#21). The choice, and the fallback if a live test shows `video_url` is unreliable up to 300 MB, is recorded in [ADR 0004](0004-instagram-login-type.md).
3. Create the Google Cloud project in Personal mode, and fall back to External + Production, never to External + Testing.
4. Create two LinkedIn apps: one with OpenID Connect and Share on LinkedIn for connecting and posting, one with Community Management only for analytics, and only if the maintainer can satisfy the organization requirements. Otherwise LinkedIn metrics are manual.
5. Use the network slugs `x`, `linkedin`, `instagram`, `youtube` in redirect URIs: `{public-base-url}/oauth/callback/{network}`. The issue fixed the pattern but not the slugs; these were chosen to match the network names used in the issues.
6. Treat the X link reply as the main cost driver and keep the monthly budget guard of #18.

## Corrections needed in other issues

The affected issues were edited with these corrections on 2026-12-17.

### #18 X adapter

- Scopes: replace `media.write` with `media` (`media.write` still works as a deprecated alias).
- Insufficient credits is HTTP 402 with type `credits-depleted`, not a 403. A 429 with type `usage-capped` is a monthly cap and must not be `Retryable` with a short backoff.
- On 429 prefer the `retry-after` header; fall back to `x-rate-limit-reset`.
- `POST /2/tweets` has a `made_with_ai` field. Consider setting it when the publication is flagged `aiGenerated`.
- `POST /2/tweets` accepts an `Idempotency-Key` header with best effort 24 hour deduplication, only when enabled for the app. Send it, but keep the lookup on resume.
- The resume lookup reads own posts: `GET /2/users/{id}/tweets` for the authenticated owner is priced at $0.001 per resource; account for it in cost accounting.
- The authorization code expires after 30 seconds: exchange it immediately in the callback.
- Refresh token rotation, the duplicate content 403 body, the 23 character URL rule, and the cost of media upload are unconfirmed. The "believed current" markers for them must stay until a live check.
- The thread costs about $0.23 with a link reply at $0.200; note this next to the budget default.

### #19 LinkedIn adapter

- Default `ahem.networks.linkedin.api-version` is `202611` (the latest on 2026-12-17). Version 202601 is sunset on 2027-01-15.
- Add `#` to the escaper's reserved list: `| { } @ [ ] ( ) < > # \ * _ ~`.
- Document limits: 100 MB, 300 pages, PDF, PPT, PPTX, DOC or DOCX.
- The post id in `x-restli-id` can be `urn:li:share:` or `urn:li:ugcPost:`. Store it as returned; the permalink pattern is `https://www.linkedin.com/feed/update/{urn}` (confirmed on 2026-12-22, #295).
- The upload target is the `uploadUrl` from initialize; send the bearer token.
- Requesting a different scope invalidates earlier tokens: changing `ahem.networks.linkedin.scopes` (see #31) forces every account to reconnect.
- `refreshPolicy()` should use a refresh token when the token response includes one (partner apps do). A self-serve app does not get one.
- Confirm with one live call that an app with only Share on LinkedIn can use `/rest/documents`, and that `urn:li:person:{sub}` is accepted as the author and owner.
- Rate limits: re-read the current figures for `/rest/posts`; the Share page figures are from 2025-02.

### #25 Instagram Reel adapter

- The AI label is available: send `is_ai_generated=true` on the container call. The manual task from #27 is a fallback for rejection only. Verify with a live test that the label that appears is the Instagram "AI info" label.
- `upload_type=resumable` is documented only for Facebook Login for Business (Unified Login); Instagram Login has no documented rupload flow. ADR 0004 chooses Instagram Login, so the Reel is published with `video_url` through the media gateway (#21).
- The container creation response already returns `id` and the rupload `uri`; use the returned `uri` instead of building it.
- Poll the container status about once per minute for at most 5 minutes (Meta's recommendation); statuses are `IN_PROGRESS`, `FINISHED`, `ERROR`, `EXPIRED`, `PUBLISHED`.
- The offset query for resuming an interrupted rupload is not documented in the pages read; plan to restart the upload step.
- Reel specs to use in `MediaConstraints`: container MP4 or MOV, H.264 or HEVC, AAC, 23 to 60 fps, 1,920 pixels maximum width, duration 3 seconds to 15 minutes, 300 MB; cover JPEG up to 8 MB.
- Limits: containers expire in 24 hours; 400 containers per 24 hours; 100 API published posts per 24 hours.

### #26 YouTube adapter

- Remove the "unaudited projects are locked to private" premise (changed on 2026-11-02). Replace "audit lock detection" with a neutral check that the final privacy status equals the requested one; a mismatch can still come from account settings.
- Quota accounting has two buckets: `videos.insert` counts uploads (1 per call, default 100 per day and 100 per minute), everything else shares 10,000 units per day. `thumbnails.set` costs 50 units. Reset is at midnight Pacific time.
- Thumbnail limit is now 50 MB (was 2 MB) and Shorts accept custom thumbnails after processing.
- The description limit is 5,000 characters, not bytes.
- Send `paidProductPlacementDetails.hasPaidProductPlacement` explicitly (`false`), because it no longer defaults to `false` since 2026-11-16.
- `containsSyntheticMedia` cannot be read back with `videos.list`; the verify step cannot check it.
- The reference documents the upload URI as `https://youtube.googleapis.com/upload/youtube/v3/videos`.
- `invalid_grant` hint: a Testing consent screen, revoked access, or 6 months without use. Recommend Personal mode (see checklist).
- The audit form contents are unconfirmed.

### #31 LinkedIn metrics adapter

- `r_member_postAnalytics` comes only with the Community Management API, which needs its own app and a registered legal organization. Document that the maintainer's app probably cannot get it, and keep manual entry as the main path.
- Because granting a new scope invalidates old tokens and the CM app is a different app, `ahem.networks.linkedin.scopes` alone is not enough: the account for analytics needs its own client id and secret (a second connection).
- The entity finder takes `entity=(share:urn%3Ali%3Ashare%3A{id})` or `entity=(ugc:urn%3Ali%3AugcPost%3A{id})`; choose by the URN type stored for the publication.
- Daily impressions are not supported for posts; reaction, comment and reshare values lag and can be higher than the UI.
- Available metric types are broader than listed (`POST_SAVE`, `POST_SEND`, `LINK_CLICKS`, `FOLLOWER_GAINED_FROM_CONTENT`, `PROFILE_VIEW_FROM_CONTENT`, others).
- Member video views and watch time exist per the overview, but the endpoint was not read; keep them empty until confirmed.
- The "202506 and later" statement is unconfirmed.
- Development tier limits to document in `docs/networks/linkedin.md`: 500 calls per app and 100 per member per day, no `BATCH_GET`, 12 months to complete the integration.

### #27 Agenda

- The "Turn on the AI label" task for Reels is a fallback, not the default path.
- The "Enter LinkedIn numbers" task at 48 hours stays valid and is likely to be the normal path.

### #36 Network documentation

- Do not describe an API audit as a prerequisite for public YouTube uploads. The audit is for quota extension only. Document the Personal mode recommendation and the 7 day Testing expiry.

## Out of scope and not checked

- Repository build: the repository has no Maven wrapper or build files yet, so `./mvnw -B verify` does not apply to this change.
- Quarkus APIs were not used (documentation only).
- Meta redirect URI validation rules and the Meta business verification process were not read.
- X app creation steps in the Developer Console were not read beyond the authentication pages cited.
