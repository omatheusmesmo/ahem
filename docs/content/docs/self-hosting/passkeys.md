---
title: Passkeys
description: The address passkeys belong to, and the setting that names it.
---

# Passkeys

Passkeys are not offered yet: no page registers one or asks for one. The server already stores what a passkey needs, and the setting below decides on which address passkeys will work. The second factor today is [TOTP](/docs/self-hosting/#second-factor-and-step-up).

## The passkey origin

A browser ties a passkey to the address of the page that created it. Set `AHEM_SECURITY_PASSKEYS_ORIGIN` to the address where **your browser opens the web UI**:

```bash
AHEM_SECURITY_PASSKEYS_ORIGIN=https://ahem.home.example
```

This is a setting of its own because it often differs from `AHEM_PUBLIC_BASE_URL`: in the [public access](/docs/self-hosting/public-access/) setup the public address serves only the OAuth callback and public media, and the web UI stays private.

| Value | Accepted |
|-------|----------|
| `https://<domain name>`, with an optional port | Yes |
| `http://localhost`, with an optional port | Yes |
| `http://` on any other host | No: browsers allow passkeys over http on localhost only |
| An IP address, such as `http://127.0.0.1:8080` | No: browsers require a domain name. Open the UI as `http://localhost:8080` instead |
| A path, a trailing slash, upper case, the default port | No: write the origin as the browser reports it |

The server checks the value when it starts and refuses to start on one it does not accept. Unset, which is the default, leaves passkeys off.

The origin is never taken from a request, so a proxy in front of the server does not change it. The relying party id is the host name of the origin. Do not set `QUARKUS_WEBAUTHN_ORIGINS` or `QUARKUS_WEBAUTHN_RELYING_PARTY_ID`: the server refuses to start when they say something of their own.

## Choose the name before you register

A passkey belongs to the host name. If the host name of the origin changes, the passkeys registered under the old one no longer work.
