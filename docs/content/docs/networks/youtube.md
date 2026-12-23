---
title: YouTube
description: Google Cloud project setup, Personal vs External consent screen rules, quotas, ToS Sec 9.1 notices, and compliance for YouTube.
---

This guide covers creating and configuring a Google Cloud project for YouTube Data API v3 access in Ahem.

> The YouTube publishing adapter itself is tracked in [#26](https://github.com/omatheusmesmo/ahem/issues/26). The OAuth client variables (`AHEM_NETWORKS_YOUTUBE_*`) and default daily cap (`AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE=5`) are already defined in `deploy/.env.example` and `application.properties`.

Facts in this guide were verified against the official Google and YouTube documentation on 2026-12-17 in [ADR 0001](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0001-platform-capabilities.md) and [ADR 0002](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md).

## What you need

- A Google Account that owns (or manages) your YouTube channel.
- A Google Cloud project (strictly **one** API project per API client per YouTube Developer Policies Sec III.D.1).
- A callback address configured as `AHEM_PUBLIC_BASE_URL`: `https` with a host name, or `http` on the same machine. Only your browser follows it; whether Google accepts a private network name is not tested in the console.

## Create the Google Cloud project and OAuth client

1. Create a new Google Cloud project and configure the OAuth consent screen.
2. **Choose User Type: `Personal`** (strongly recommended for a single maintainer):
   - `Personal` is a **one-time choice at project creation** and cannot be changed afterwards. See [Google Cloud Personal mode setup](https://support.google.com/cloud/answer/15544987#personal-mode-onboarding) and [OAuth audience documentation](https://support.google.com/cloud/answer/15549945).
   - It restricts authorization strictly to the Google Account that created the project, with **no app verification**, **no unverified app screen**, **no user cap**, and **no 7-day refresh token expiry**.
   - Attempting to authorize a different Google Account fails with `client_user_mismatch`.
   - **Avoid `External` + `Testing`**: Google expires refresh tokens issued under an `External` consent screen in `Testing` status after **7 days** (except when requesting only name, email, and profile scopes).
   - **Fallback for Brand Account channels**: if a live test shows `Personal` mode rejects your Brand Account channel, create an `External` project and set publishing status to **In production** (accepting the unverified app screen and the 100 new-user cap for unverified sensitive scopes) instead of leaving it in `Testing`.
3. Enable **YouTube Data API v3** in the project.
4. Create an OAuth 2.0 client of type **Web application**.
5. Add this **Authorized redirect URI**:

   ```text
   {AHEM_PUBLIC_BASE_URL}/oauth/callback/youtube
   ```

6. Keep the **Client ID** and **Client Secret** for [Give Ahem the credentials](#give-ahem-the-credentials). Never commit them or embed them in source code.

## Scopes

Minimal scopes planned for Ahem (per Google API Services User Data Policy, request only scopes actually used):

- `https://www.googleapis.com/auth/youtube.upload`
- `https://www.googleapis.com/auth/youtube.readonly`
- Optional for channel/video analytics: `https://www.googleapis.com/auth/yt-analytics.readonly`

Request offline access so Google returns a refresh token.

## Give Ahem the credentials

In the web UI open **Accounts**. The YouTube panel shows the redirect URL to register and takes the client id and the client secret. Saving needs the `approver` role and a fresh second factor, and needs no restart. The secret is stored encrypted and never shown again. Then follow **Continue to YouTube authorization**. The same is available over the API with `PUT /api/v1/me/network-apps/youtube`.

The form checks only that each value has no spaces or special characters inside. YouTube checks the values themselves when you authorize.

### With environment variables instead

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

## No API audit required for public uploads

As of **2026-11-02**, videos uploaded via `videos.insert` from unverified API projects are **no longer restricted to private viewing mode** ([YouTube Data API revision history](https://developers.google.com/youtube/v3/revision_history), [Quota and Compliance Audits](https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits)).

You do **not** need a YouTube API Compliance Audit to upload `public` or `unlisted` videos within your default quota. The audit is required only if you request quota extensions beyond the default allocation.

Creator account defaults can still force an upload to `private`, so verify the resulting privacy status after upload.

## Token lifetime and the 90-day inactivity rule

- Under **External + Testing**, refresh tokens expire after **7 days**. Use **Personal** mode (or External + Production) to avoid this.
- Refresh tokens also stop working after **6 months of non-use**, upon user revocation, or past **100 refresh tokens** per account per client ID ([Google OAuth 2.0 docs](https://developers.google.com/identity/protocols/oauth2)).
- **90-day inactivity curtailment (Developer Policies Sec III.D.4)**: an API project that stays inactive for **90 consecutive days** may have its quota or credentials curtailed or disabled. If Ahem sits idle for nearly three months, check project status in Google Cloud Console before scheduling uploads.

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
  - `snippet.description`: max **5,000 characters** (not bytes). Reject over-limit inputs rather than silently truncating (Developer Policies Sec III.C).
  - Custom thumbnails (`thumbnails.set`): up to **50 MB** (50 quota units). Shorts accept custom thumbnails after processing.
  - `status.publishAt`: allowed only when `privacyStatus=private` and the video has never been published.

## Required notices, disclosures, and legal links (ADR 0002)

### ToS Section 9.1 upload certification

Any interface triggering a YouTube upload must visibly display this exact certification text before approval/upload:

> By clicking 'upload,' you certify that the content you are uploading complies with the YouTube Terms of Service (including the YouTube Community Guidelines) at https://www.youtube.com/t/terms. Please be sure not to violate others' copyright or privacy rights.

The web UI, the [CLI](/docs/cli/#youtube-publications) and the MCP approval preview show this text.

### Made for Kids, synthetic media, and paid promotion

- **Made for Kids (`selfDeclaredMadeForKids`)**: explicitly designate whether the video is made for kids before upload (or notify immediately after upload to set it in YouTube Studio). Never hardcode `false` silently without explicit confirmation at approval time.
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
