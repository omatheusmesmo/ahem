---
title: Networks
description: Developer app setup for each supported network.
---

Ahem connects to each social network using your own developer app and OAuth credentials. Credentials are passed through environment variables (`AHEM_NETWORKS_<NETWORK>_*`) and never stored in the repository.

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

Only `/oauth/callback/` and `/public/media/` need to be reachable externally. See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx examples.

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

For a network that is not ready, `/ui/accounts` shows the instance administrator what is missing, by variable name:

- `AHEM_NETWORKS_<NETWORK>_ENABLED`, when the network is off.
- `AHEM_NETWORKS_<NETWORK>_CLIENT_ID` and `AHEM_NETWORKS_<NETWORK>_CLIENT_SECRET`, when they are not set.
- `AHEM_PUBLIC_BASE_URL`, when it is not an `https` address.

It also shows the exact callback URL to register and a link to the guide of the network. It never shows the value of a setting other than that URL. Restart the server after changing a variable. Other users only see that the administrator has to enable the network.

With an `http` public address, **Connect** is still offered for a network that has its credentials: some networks accept an `http` callback for local use, others refuse it.

While no account is connected, the dashboard points to the Accounts page.

## Connecting an account

Once a network's app credentials are set and `AHEM_NETWORKS_<NETWORK>_ENABLED=true` is active, start the OAuth flow with an `admin` API key (or from `/ui/accounts`):

```shell
curl -X POST \
  -H "Authorization: Bearer $ADMIN_KEY" \
  http://127.0.0.1:8080/api/v1/accounts/connect/<network>
```

Open the returned authorization URL in a browser, approve the permissions, and wait for the redirect back to `/ui/accounts`. Check connected account status and token expiry with `GET /api/v1/accounts/health`.
