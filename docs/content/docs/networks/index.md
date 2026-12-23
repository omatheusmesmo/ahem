---
title: Networks
description: Developer app setup for each supported network.
---

Ahem connects to each social network using your own developer app and OAuth credentials. Enter the client id and secret on the **Accounts** page of the web UI, where they are stored encrypted, or give the server a default app with environment variables (`AHEM_NETWORKS_<NETWORK>_*`). Never put them in the repository.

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

## Connecting an account

With an app saved for the network, or a server app configured, use **Connect** on `/ui/accounts`, or start the OAuth flow with an API key of the `approver` role:

```shell
curl -X POST \
  -H "Authorization: Bearer $APPROVER_KEY" \
  http://127.0.0.1:8080/api/v1/accounts/connect/<network>
```

Open the returned authorization URL in a browser, approve the permissions, and wait for the redirect back to `/ui/accounts`. Check connected account status and token expiry with `GET /api/v1/accounts/health`.
