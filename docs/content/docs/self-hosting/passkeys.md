---
title: Passkeys
description: Register and remove passkeys, and the setting that names the address they belong to.
---

# Passkeys

You can register and remove passkeys. Nothing asks for one yet: signing in and confirming an action still take a code from your authenticator app or a recovery code, so a passkey does not protect you against phishing until that ships. The second factor today is [TOTP](/docs/self-hosting/#second-factor-and-step-up).

## Add or remove a passkey

Passkeys are on the **Security** page of the web UI.

1. Set the [passkey origin](#the-passkey-origin) and open the web UI at exactly that address.
2. [Enrol an authenticator app](/docs/self-hosting/#second-factor-and-step-up), if you have not. Its recovery codes are what gets you in without a passkey.
3. Under **Passkeys**, choose **Add a passkey**. If your last code is older than the step-up window, you are asked for one first.
4. Give the passkey a name and choose **Create passkey**. Your browser asks for a fingerprint, a face, a PIN or a security key.

The page lists each passkey with its name, host, when it was added and when it was last used. **Remove** deletes it on the server and needs a fresh code too. Delete it from the device or the password manager as well, because Ahem cannot do that for you. You can have 10.

Adding or removing a passkey signs out your other web sessions. Both are written to the audit log (`PASSKEY_REGISTERED`, `PASSKEY_REMOVED`) and are among the [security alerts](/docs/self-hosting/security-alerts/) that are on by default. Nobody else can remove your passkeys, an administrator neither.

The page that creates a passkey is the only one in the web UI that runs a script. It is served by Ahem itself.

## The passkey origin

A browser ties a passkey to the address of the page that created it. Set `AHEM_SECURITY_PASSKEYS_ORIGIN` to the address where **your browser opens the web UI**:

```bash
AHEM_SECURITY_PASSKEYS_ORIGIN=https://ahem.home.example
```

This is a setting of its own, and Ahem does not fill it from `AHEM_PUBLIC_BASE_URL`, even when both name the same address. A passkey is tied to one host name, so the name is something you choose on purpose.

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

A passkey belongs to the host name. If the host name of the origin changes, the passkeys registered under the old one no longer work. The **Security** page marks them, so that you can remove them.
