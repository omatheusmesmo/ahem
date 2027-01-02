---
title: YouTube
description: Google Cloud project setup, Personal vs External consent screen rules, quotas, ToS Sec 9.1 notices, and compliance for YouTube.
---

Ahem connects to your YouTube channel with the OAuth client of your own Google Cloud project and publishes approved videos with the YouTube Data API v3.

## TL;DR

1. In Ahem, open **Accounts** and copy the redirect URL of the YouTube panel. It ends in `/oauth/callback/youtube`.
2. Open the [Personal mode onboarding page](https://console.cloud.google.com/auth/overview/personal) with the Google Account of your channel, choose **Web application** and add that redirect URL.
3. Copy the **Client ID** and **Client secret** before you close the dialog.
4. Enable **YouTube Data API v3** in the API Library of the same project. Without it the connection fails at the last step.
5. In Ahem, **Add your developer app**, **Save**, then **Continue to YouTube authorization**.

The reference sections were verified against the official Google and YouTube documentation on 2026-12-17 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md) and [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md).

The walkthrough (Before you start to If connecting fails) was checked against the official pages it links, on the date next to each link. The portal changes often: if a label differs, follow the official page.

## Before you start

- A Google Account that owns or manages your YouTube channel.
- **One** Google Cloud project for this use ([YouTube Developer Policies](https://developers.google.com/youtube/terms/developer-policies), section III.D.1, checked 2026-12-22). Personal mode, below, is the simplest.
- The `approver` role in Ahem and an authenticator app: saving an app and connecting need a fresh second factor.
- A callback address, `AHEM_PUBLIC_BASE_URL`, set by whoever runs the server: `https` with a host name (not an IP address), or `http` on the same machine ([Using OAuth 2.0 for Web Server Applications](https://developers.google.com/identity/protocols/oauth2/web-server), checked 2026-12-22). Only your browser follows it. Whether Google accepts a private network name is not tested in the console.

## Create the Google Cloud project and OAuth client

First copy the **Redirect URL to register in your developer app** from the YouTube panel of the **Accounts** page. It ends in `/oauth/callback/youtube`.

1. Open the [Personal mode onboarding page](https://console.cloud.google.com/auth/overview/personal) signed in with the account that owns the channel. Choose a **Personal mode project**, or **Create a new project**; with none yet, one is created when you continue ([Get started with the Google Auth Platform](https://support.google.com/cloud/answer/15544987), checked 2026-12-23).
2. **Application type**: **Web application**. Enter the redirect URL under the authorized redirect URIs, accept the Terms of Service and press **Continue** (same page, checked 2026-12-23).
3. In the **OAuth client created** dialog, copy the **Client ID** and **Client secret**, or **Download JSON**. The full secret is not shown again after you close it (same page, checked 2026-12-23). Never commit it.
4. Open the [API Library](https://console.cloud.google.com/apis/library), find **YouTube Data API v3** and press **Enable** ([Web Server Applications](https://developers.google.com/identity/protocols/oauth2/web-server), checked 2026-12-23). If you turn on `AHEM_NETWORKS_YOUTUBE_ANALYTICS_ENABLED`, enable the **YouTube Analytics API** the same way.

What Personal mode means ([source](https://support.google.com/cloud/answer/15544987), checked 2026-12-23):

- Only the Google Account that created the project can authorize it. Another account gets `client_user_mismatch`.
- No app verification, no unverified app screen, no user cap and no 7-day expiry of test tokens.
- It is chosen once: a Personal project cannot become External, and an External one cannot become Personal.

### If Personal mode does not work for your channel

Whether a Brand Account channel can be authorized in Personal mode is not confirmed. If yours is refused, make a second project with an **External** audience:

1. On the [Google Auth Platform overview](https://console.developers.google.com/auth/overview), press **GET STARTED** and fill **App Name**, **User support email**, **Audience** (**External**) and the contact information ([source](https://support.google.com/cloud/answer/15544987), checked 2026-12-23).
2. On the **Clients** page, **CREATE CLIENT**, application type **Web application**, add the redirect URL and **Create** ([Manage OAuth Clients](https://support.google.com/cloud/answer/15549257), checked 2026-12-23).
3. Enable **YouTube Data API v3** as above.
4. On the **Audience** page press **Publish app** ([Manage App Audience](https://support.google.com/cloud/answer/15549945), checked 2026-12-23). In **Testing** status a test user's authorization ends 7 days after consent. An unverified app shows the unverified app screen and allows 100 new users in total (same page).

## Give Ahem the credentials

The **YouTube** panel of the **Accounts** page needs the `approver` role. It also links to the YouTube Terms of Service, the Google Privacy Policy and the page that revokes access.

1. In the panel, open **Add your developer app**, fill **Client id** and **Client secret**, then **Save**. If your last second factor check is older than 15 minutes, Ahem shows **Confirm your identity** first: enter a **Verification code or recovery code**, **Confirm**, then enter the two values again, because the form is not kept.
2. Ahem answers **Developer app saved.** The secret is stored encrypted and never shown again. No restart is needed.

The form checks only that each value has no spaces or special characters inside. YouTube checks the values themselves when you authorize. The same is available over the API with `PUT /api/v1/me/network-apps/youtube`.

## Authorize

1. Press **Continue to YouTube authorization** at the top of the page (or **Connect YouTube with your app** in the panel later).
2. Sign in with the Google Account of your channel and allow the access Ahem asks for.
3. Google sends your browser back and the account appears in the panel, with **Connection expires** and **Renewal**.

Open Ahem at the same address as the redirect URL: the sign-in cookie of another address does not come back with you.

## How long the connection lasts

No fixed date while Ahem keeps renewing it: see [When a connection ends](/docs/networks/#when-a-connection-ends). Google ends a refresh token in the cases below ([Google OAuth 2.0](https://developers.google.com/identity/protocols/oauth2), checked 2026-12-22).

- Under **External + Testing**, refresh tokens expire after **7 days**. Use **Personal** mode (or External + Production) to avoid this.
- Refresh tokens also stop working after **6 months of non-use**, upon user revocation, or past **100 refresh tokens** per account per client ID ([Google OAuth 2.0 docs](https://developers.google.com/identity/protocols/oauth2)).
- **90-day inactivity curtailment (Developer Policies Sec III.D.4)**: an API project that stays inactive for **90 consecutive days** may have its quota or credentials curtailed or disabled. If Ahem sits idle for nearly three months, check project status in Google Cloud Console before scheduling uploads.

## If connecting fails

Before it sends you to YouTube, the Accounts page checks the address of the server and lists what to change in the panel; [Checks before connecting](/docs/networks/#checks-before-connecting) has the rules. If YouTube sends you back without a connection, Ahem shows **YouTube was not connected** with the cause:

| What Ahem says | What to do |
| --- | --- |
| The request was declined at YouTube, or the sign-in was cancelled. | Connect again and approve every permission. |
| YouTube refused the callback address. It may differ from the one registered in your developer app, or the authorization code expired. | Register exactly the address the page shows, then connect again. |
| Your developer app is not allowed to do this: its type or its products do not match. | Use an OAuth client of type Web application with the YouTube Data API enabled, and register the redirect URL. |
| YouTube did not accept the client id and client secret. | Copy both again from Google, rotating the secret if you lost it, save them in Ahem and connect again. To change the client id, disconnect the accounts of the app first. |
| The authorization code expired or was already used. | Connect again and do not reload the page that comes back from YouTube. |
| YouTube could not finish the request right now. | Wait a few minutes and connect again. |
| YouTube accepted the sign-in but refused to say which account it is: the YouTube Data API v3 is not enabled for the Google Cloud project of the app. | Enable **YouTube Data API v3** in that project, wait a minute and connect again. |
| YouTube accepted the sign-in, but the account you signed in with has no channel. | Create a channel for it, or sign in with the account that owns the channel, then connect again. |
| YouTube accepted the sign-in but refused to say which account it is. | Check that **YouTube Data API v3** is enabled in the project and that the Google Account has a channel, then connect again. |
| The connection did not finish. | Start it again from the Accounts page, signed in at the address of the redirect URL. Check that the app has that redirect URL. |
| The administrator of your organization blocks this app. | Use an account outside that organization, or ask its administrator to allow the app ([`admin_policy_enforced` and `org_internal`](https://developers.google.com/identity/protocols/oauth2/web-server), checked 2026-12-23). |

Google may also stop you on its own page: `redirect_uri_mismatch` means the address is not registered exactly ([source](https://developers.google.com/identity/protocols/oauth2/web-server), checked 2026-12-23), and `client_user_mismatch` means another account than the creator of a Personal project ([source](https://support.google.com/cloud/answer/15544987), checked 2026-12-23). Errors that appear later are in [Common errors and what to expect](#common-errors-and-what-to-expect).

## Server app from environment variables

The variables give the server a default app, used by the instance administrator (other users save their own app). A change needs a restart, and the Accounts page says when a network is set up this way. An app saved in the web UI takes precedence for its owner.

```dotenv
AHEM_NETWORKS_YOUTUBE_ENABLED=true
AHEM_NETWORKS_YOUTUBE_CLIENT_ID=<your-google-client-id>
AHEM_NETWORKS_YOUTUBE_CLIENT_SECRET=<your-google-client-secret>
```

Optional daily cap override, set in `deploy/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE` | `5` | Conservative per-channel daily upload cap enforced locally by Ahem. |

## Scopes

Ahem asks for these scopes, changeable with `AHEM_NETWORKS_YOUTUBE_SCOPES`:

- `https://www.googleapis.com/auth/youtube.upload`
- `https://www.googleapis.com/auth/youtube.readonly`
- `https://www.googleapis.com/auth/yt-analytics.readonly`, added only when `AHEM_NETWORKS_YOUTUBE_ANALYTICS_ENABLED` is `true`

It asks for offline access, so Google returns a refresh token.

## No API audit required for public uploads

As of **2026-11-02**, videos uploaded via `videos.insert` from unverified API projects are **no longer restricted to private viewing mode** ([YouTube Data API revision history](https://developers.google.com/youtube/v3/revision_history), [Quota and Compliance Audits](https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits)).

You do **not** need a YouTube API Compliance Audit to upload `public` or `unlisted` videos within your default quota. The audit is required only if you request quota extensions beyond the default allocation.

Creator account defaults can still force an upload to `private`, so verify the resulting privacy status after upload.

## Quotas, limits, and daily caps

YouTube Data API v3 uses two quota buckets that reset at **midnight Pacific Time** ([Quota Calculator](https://developers.google.com/youtube/v3/determine_quota_cost)):

| Bucket / endpoint | Cost | Default limit |
| --- | --- | --- |
| `videos.insert` | 1 unit | **100 uploads/day** and 100/minute per project |
| General pool (`thumbnails.set` = 50, `videos.list` = 1, `channels.list` = 1) | per method | **10,000 units/day** |

- **Ahem conservative daily cap**: default **`5` uploads per day** per channel (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE`), staying far below the 100/day API limit.
- **Upload and metadata limits**:
  - Upload URI: `https://youtube.googleapis.com/upload/youtube/v3/videos` (max file size 256 GiB).
  - `snippet.title`: max **100 characters**, no `<` or `>`.
  - `snippet.description`: max **5,000 characters** (not bytes), no `<` or `>` (write `List` instead of `List<T>`, and `at least` instead of `>=`). Reject over-limit inputs rather than silently truncating (Developer Policies Sec III.C).
  - Custom thumbnails (`thumbnails.set`): up to **50 MB** (50 quota units). Shorts accept custom thumbnails after processing.
  - `status.publishAt`: allowed only when `privacyStatus=private` and the video has never been published.

## Required notices, disclosures, and legal links (ADR 0002)

### ToS Section 9.1 upload certification

Any interface triggering a YouTube upload must visibly display this exact certification text before approval/upload:

> By clicking 'upload,' you certify that the content you are uploading complies with the YouTube Terms of Service (including the YouTube Community Guidelines) at https://www.youtube.com/t/terms. Please be sure not to violate others' copyright or privacy rights.

The web UI, the [CLI](/docs/cli/#youtube-publications) and the MCP approval preview show this text.

### Made for Kids, synthetic media, and paid promotion

- **Made for Kids (`selfDeclaredMadeForKids`)**: explicitly designate whether the video is made for kids before upload (or notify immediately after upload to set it in YouTube Studio). Never hardcode `false` silently without explicit confirmation at approval time.
  You can declare the value beforehand in a [kit](/docs/kit-format/), with `ahem pub set --made-for-kids`, in the web UI or over MCP. The approval shows the stored value for you to confirm. A publication of another network that is given a value is refused.
- **Synthetic media (`status.containsSyntheticMedia`)**: set to `true` when `aiGenerated=true` to disclose realistic altered or synthetic content. YouTube echoes this field on write responses but does **not** return it from `videos.list`.
- **Paid promotion (`paidProductPlacementDetails.hasPaidProductPlacement`)**: since 2026-11-16, this field no longer defaults to `false`; send it explicitly on `videos.insert`.

### Required Terms, Privacy, and revocation links

Per YouTube Developer Policies Sec III.A, users must have accessible links to:

- [YouTube Terms of Service](https://www.youtube.com/t/terms)
- [Google Privacy Policy](https://policies.google.com/privacy)
- [Google Security permissions settings](https://security.google.com/settings/security/permissions) (where OAuth access can be revoked at any time)

### Data handling, retention, and branding

- **No caching YouTube audiovisual content** (Sec III.E.1): Ahem stores only your own local source media uploaded before publishing.
- **30-day reconfirmation** (Sec III.E.4): stored YouTube video statistics/analytics ("Authorized Data") can be retained beyond 30 days only when authorization and video existence are rechecked every **30 days**. Non-authorized API data is capped at 30 calendar days.
- **Revocation and deletion** (Sec III.D.2): disconnecting an account revokes the Google OAuth token and deletes stored tokens and YouTube Authorized Data immediately (policy ceiling: 7 calendar days on user request, 30 calendar days after external revocation).
- **Branding** ([YouTube Branding Guidelines](https://developers.google.com/youtube/terms/branding-guidelines)): do not use "YouTube" or "YT" in the app name; official icons must be at least 12px tall (logos 20px), unmodified, and link back to YouTube content or the YouTube section.

## Common errors and what to expect

| Error | Cause | What to do |
| --- | --- | --- |
| `invalid_grant` | Consent screen is `External` + `Testing` (7-day expiry), user revoked access, or 6 months of inactivity. | Switch to a `Personal` project (or `External` + `In production`), then reconnect the account. |
| `client_user_mismatch` | Tried to authorize a different Google Account on a `Personal` mode project. | Sign in with the project creator's account, or use `External` + `In production` if the channel is on another account. |
| `quotaExceeded` | Daily upload or general quota bucket exhausted. | Wait until after **midnight Pacific Time**; do not create a second Google Cloud project. |
| Video saved as `private` | Creator channel default upload privacy overrode omitted or requested status. | Check the channel's upload defaults in YouTube Studio and verify post-upload privacy status. |
