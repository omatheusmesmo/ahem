---
title: Networks
description: Developer app setup for each supported network.
---

Ahem connects to each social network using your own developer app and OAuth credentials. Enter the client id and secret on the **Accounts** page of the web UI, where they are stored encrypted, or give the server a default app with environment variables (`AHEM_NETWORKS_<NETWORK>_*`). Never put them in the repository.

## TL;DR

1. Open **Accounts** in Ahem at the address of the instance and confirm your second factor when asked.
2. Pick a network and follow its guide: [LinkedIn](/docs/networks/linkedin/), [YouTube](/docs/networks/youtube/), [X](/docs/networks/x/), [Instagram](/docs/networks/instagram/). Each one starts with the short version.
3. In the developer portal of the network, register the redirect URL that the panel shows.
4. Back in Ahem, **Add your developer app**, **Save**, then **Continue to ... authorization**.
5. Invited to somebody's instance? Start at [Connect your accounts as an invited user](/docs/networks/invited-users/).

## Compare the networks

| Network | Setup effort | Cost | Upkeep | Address the instance needs |
| --- | --- | --- | --- | --- |
| [X](/docs/networks/x/) | One app, one confidential client, credits and a spending limit. | Pay per use: $0.015 a post, $0.200 a post with a URL ([pricing](https://docs.x.com/x-api/getting-started/pricing), checked 2026-12-23). | Keep credits in the account. Ahem renews the connection. | A callback address: `https`, or `http://127.0.0.1` ([Developer apps](https://docs.x.com/fundamentals/developer-apps), checked 2026-12-23). |
| [LinkedIn](/docs/networks/linkedin/) | A LinkedIn Page, a privacy policy, a logo and two self-serve products. | No price is named for the self-serve products ([Getting access](https://learn.microsoft.com/en-us/linkedin/shared/authentication/getting-access), checked 2026-12-22). | Reconnect every 60 days. | A callback address in `https` ([OAuth flow](https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow), checked 2026-12-23). |
| [Instagram](/docs/networks/instagram/) | A professional account and a Meta app (unified login also needs a business portfolio). Pasting a token needs no redirect URL and no app secret. | No price is named on the pages read ([overview](https://developers.facebook.com/docs/instagram-platform/overview), checked 2026-12-22). | Ahem renews an Instagram login token; a unified login token lasts as its configuration says. Meta may withdraw a permission unused for 28 days ([Platform Terms](https://developers.facebook.com/terms/), section 7.e.iii, checked 2026-12-22). | A public `https` address for `/public/media/`. OAuth also needs an `https` callback address; a pasted token does not. |
| [YouTube](/docs/networks/youtube/) | A Google Cloud project in Personal mode, the API enabled and one OAuth client. | No price is named; uploads count against a default quota ([Quota](https://developers.google.com/youtube/v3/determine_quota_cost), checked 2026-12-17). | Ahem renews the connection. Google ends it after 6 months unused ([OAuth 2.0](https://developers.google.com/identity/protocols/oauth2), checked 2026-12-22). | A callback address: `https` with a host name, or `http` on the same machine ([Web server](https://developers.google.com/identity/protocols/oauth2/web-server), checked 2026-12-22). |

A callback address is only followed by your browser. How long each connection lasts is under [When a connection ends](#when-a-connection-ends). Invited to somebody's instance? See [Connect your accounts as an invited user](/docs/networks/invited-users/).

## Redirect URI convention

Every network uses the same callback pattern:

```text
{AHEM_PUBLIC_BASE_URL}/oauth/callback/{network}
```

| Network | Slug | Redirect URI | Guide |
| --- | --- | --- | --- |
| X | `x` | `{AHEM_PUBLIC_BASE_URL}/oauth/callback/x` | [X setup guide](/docs/networks/x/) |
| LinkedIn | `linkedin` | `{AHEM_PUBLIC_BASE_URL}/oauth/callback/linkedin` | [LinkedIn setup guide](/docs/networks/linkedin/) |
| Instagram | `instagram` | `{AHEM_PUBLIC_BASE_URL}/oauth/callback/instagram` | [Instagram setup guide](/docs/networks/instagram/) |
| YouTube | `youtube` | `{AHEM_PUBLIC_BASE_URL}/oauth/callback/youtube` | [YouTube setup guide](/docs/networks/youtube/) |

Use the exact same URI in both the developer portal and `AHEM_PUBLIC_BASE_URL`. A trailing slash, scheme difference (`http` vs `https`), or different port causes a redirect mismatch.

Your browser has to reach `/oauth/callback/`, which a private network can be enough for ([which address each network needs](/docs/self-hosting/#which-address-each-network-needs)). Only `/public/media/`, for Instagram, has to be reachable from the internet, at `AHEM_PUBLIC_MEDIA_BASE_URL`. See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx examples.

## Shared platform rules

All four network adapters follow the baseline rules in [ADR 0002: Platform terms](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0002-platform-terms.md):

- **Official APIs only**: no scraping, no undocumented endpoints, no browser automation, and no stored social network passwords.
- **No engagement automation**: Ahem never likes, follows, comments on other people's posts, sends DMs, or solicits engagement. It publishes only your approved content (including self-authored replies inside your own X thread) and reads your own metrics.
- **Human approval before publish**: every publication requires explicit human approval (`APPROVED`) before leaving Ahem. `AHEM_APPROVAL_REQUIRED=false` never bypasses approval for LinkedIn or Instagram.
- **One app per network per use case**: used only for your own accounts. The only exception is LinkedIn, where the Community Management API requires a separate app. Never create extra apps to bypass rate limits or quotas.
- **Conservative daily caps**: Ahem enforces local per-account daily publishing caps below documented platform limits (`x`: 30, `linkedin`: 5, `instagram`: 10, `youtube`: 5).
- **Respect limits and policy rejections**: Ahem honors `Retry-After` and platform rate-limit headers, and never retries policy, duplicate content, or permission rejections.
- **Disconnect purge**: deleting an account (`DELETE /api/v1/accounts/{id}`) revokes tokens where supported and immediately deletes encrypted OAuth tokens and cached profile data from the vault.

## What the Accounts page shows

For each network, a user with the `approver` role sees a link to the developer portal and to the guide, the redirect URL to register, and a form for the client id and secret of their own app. Saving and removing need a fresh second factor, take effect at once and are written to the audit log. The secret is never shown again. After saving, the page offers **Continue to authorization**. The form refuses a value with spaces or special characters inside. It does not ask the network whether the values are right: a wrong one shows up when you authorize. To change the client id or remove an app, disconnect its accounts first.

When the server has an app of its own for a network, set by environment variables, the page says so.

The instance administrator also sees which server settings are missing, by variable name:

- `AHEM_NETWORKS_<NETWORK>_ENABLED`, when the network is off.
- `AHEM_NETWORKS_<NETWORK>_CLIENT_ID` and `AHEM_NETWORKS_<NETWORK>_CLIENT_SECRET`, when they are not set.

These need a restart. The client id and secret variables are not needed for an app saved on the page. The page never shows the value of a setting other than the redirect URL.

## Checks before connecting

Before it sends you to a network, the Accounts page checks what can be checked on the server and says what to change. A check stops the connection only where the network documents a refusal: an `http` callback address that is not on the same machine, an IP address as the YouTube callback host, and, for Instagram, a public media address that is not `https` or is on the same machine. The rest is advice, for example that X documents `127.0.0.1` rather than `localhost`. The REST API starts a connection without these checks.

When the network sends you back without a connection (declined consent, callback address mismatch, wrong app type, wrong client secret, expired code), the page names the cause and the fix, with the exact callback address where that is the fix. API clients keep receiving `application/problem+json`.

While no account is connected, the dashboard points to the Accounts page.

## When a connection ends

A connection lasts as long as the network lets its tokens live. Where the network gives a way to renew them, Ahem renews them on its own and you do nothing. Where it does not, you have to reconnect the account before the date.

| Network | How long it lasts | Who renews it |
| --- | --- | --- |
| X | No fixed date while Ahem keeps renewing | Ahem, with the refresh token X issues for `offline.access` |
| LinkedIn | 60 days | You: a self-serve app gets no refresh token |
| Instagram | About 60 days from the last renewal | Ahem, once the token is 24 hours old and close to its end |
| YouTube | No fixed date while Ahem keeps renewing | Ahem, unless Google ends the refresh token (see the [YouTube guide](/docs/networks/youtube/)) |

The guide of each network has the details. An account that should renew itself and has no refresh token is treated as one you have to reconnect.

For each account, the Accounts page shows **Connection expires** (a date, or "no fixed date") and **Renewal** ("Ahem renews it" or "You have to reconnect"), with a **Reconnect** button that authorizes again through the same developer app and keeps the account, its publications and its schedule. Authorizing as a different account on the network adds that account, it does not replace the first.

When the end of a connection that only you can renew is closer than `AHEM_OAUTH_WARNING_WINDOW` (7 days by default):

- the Accounts page says that the connection expires soon;
- the calendar marks every publication scheduled after that date, with a link to reconnect;
- your webhook, or the webhook of the instance for the instance administrator, receives the event `account.connection_expiring` once for each end date. A delivery that fails is tried again at the next run.

```json
{
  "event": "account.connection_expiring",
  "text": "The connection to LinkedIn expires on 2027-02-20. Reconnect it on the Accounts page.",
  "accountId": "0c1f6f0e-5a8a-4a57-9a3b-6f6f6c0d2b11",
  "network": "LINKEDIN",
  "handle": "@you",
  "expiresAt": "2027-02-20T10:00:00Z",
  "occurredAt": "2027-02-13T10:05:00Z",
  "attachments": [
    {
      "color": "#efa51c",
      "title": "Connection expiring",
      "title_link": "https://ahem.example.com/ui/accounts",
      "fields": [
        { "title": "Account", "value": "`@you`", "short": true },
        { "title": "Network", "value": "LinkedIn", "short": true },
        { "title": "Expires", "value": "2027-02-20", "short": true },
        { "title": "When", "value": "2027-02-13 10:05 UTC", "short": true }
      ],
      "footer": "Ahem",
      "ts": 1802513100,
      "mrkdwn_in": ["fields"]
    }
  ]
}
```

`attachments` is the card that Slack and Discord show: read [What you see in Discord and Slack](/docs/self-hosting/security-alerts/#what-you-see-in-discord-and-slack).

A connection the network ended ahead of its date (a revoked permission, for example) gets no warning in advance: the account asks for a new connection when Ahem finds out.

## Before you fill a form

Three things stop most first attempts, on every network:

- **Open Ahem at the address of the redirect URL.** The sign-in cookie belongs to one address. If you saved the app at another one (a private network name, for example), the browser comes back from the network without your session.
- **The second factor comes first.** When your last check is older than 15 minutes, **Save** and **Connect with the token** answer with **Confirm your identity**. After the code is accepted the form is empty and nothing was saved: Ahem does not keep a secret across the redirect. Enter the values again.
- **The network has to be on.** When the page names `AHEM_NETWORKS_<NETWORK>_ENABLED`, the administrator turns the network on and restarts the server before anything else works.

## Connecting an account

With an app saved for the network, or a server app configured, use **Connect** on `/ui/accounts`, or start the OAuth flow with an API key of the `approver` role:

```shell
curl -X POST \
  -H "Authorization: Bearer $APPROVER_KEY" \
  http://127.0.0.1:8080/api/v1/accounts/connect/<network>
```

Open the returned authorization URL in a browser, approve the permissions, and wait for the redirect back to `/ui/accounts`. Check connected account status and token expiry with `GET /api/v1/accounts/health`.
