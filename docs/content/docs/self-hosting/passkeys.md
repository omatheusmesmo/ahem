---
title: Passkeys
description: Sign in and confirm actions with a passkey, register and remove them, refuse authenticator codes with passkey only, and name the address passkeys belong to.
---

# Passkeys

A passkey is a second factor beside [TOTP](/docs/self-hosting/#second-factor-and-step-up) in the web UI. It does not replace your password, and it does not replace the authenticator app: you choose at each step which of the two to use.

## TL;DR

1. Set `AHEM_SECURITY_PASSKEYS_ORIGIN` to the address where your browser opens the web UI.
2. Enrol an authenticator app, if you have not, and keep the recovery codes.
3. On the **Security** page, choose **Add a passkey**.
4. Give it a name and choose **Create passkey**.
5. To sign in, enter your password, then choose **Use a passkey** and **Use passkey**.
6. Optional: choose **Turn passkey only on** to refuse authenticator codes.

A browser uses a passkey only on the address it was made for, so a fake sign-in page cannot relay it. A code can still be asked for and relayed by such a page, so, as long as Ahem accepts your codes, a passkey protects you only when you use it and are wary of a page that asks for a code instead. [Passkey only](#passkey-only) makes Ahem refuse them.

## Add or remove a passkey

Passkeys are on the **Security** page of the web UI.

1. Set the [passkey origin](#the-passkey-origin) and open the web UI at exactly that address.
2. [Enrol an authenticator app](/docs/self-hosting/#second-factor-and-step-up), if you have not. Its recovery codes are what gets you in without a passkey.
3. Under **Passkeys**, choose **Add a passkey**. If your last code is older than the step-up window, you are asked for one first.
4. Give the passkey a name and choose **Create passkey**. Your browser asks for a fingerprint, a face, a PIN or a security key.

The page lists each passkey with its name, host, when it was added and when it was last used. **Remove** deletes it on the server and needs a fresh code too. Delete it from the device or the password manager as well, because Ahem cannot do that for you. You can have 10.

Adding or removing a passkey signs out your other web sessions. Both are written to the audit log (`PASSKEY_REGISTERED`, `PASSKEY_REMOVED`) and are among the [security alerts](/docs/self-hosting/security-alerts/) that are on by default. Nobody else can remove your passkeys, an administrator neither.

## Sign in with a passkey

1. Enter your username and password.
2. On **Two-factor verification**, choose **Use a passkey**, then **Use passkey**. Your browser asks for a fingerprint, a face, a PIN or a security key.

The button is there when you have a passkey of the host name the server is set up for. A code or a recovery code still works on the same page, or only a recovery code with [passkey only](#passkey-only) on.

A passkey sign-in opens the same web session as a code: the same timeouts, lockout, rate limits and [access proxy](/docs/self-hosting/public-access/) binding. A refused passkey counts towards the lockout like a wrong code. The audit log records `LOGIN_SUCCESS`, `LOGIN_TOTP_FAILED` or `LOGIN_LOCKED` with `passkey` as the target.

## Confirm an action with a passkey

When an action asks for a fresh second factor, **Confirm your identity** offers **Use a passkey** too. It counts exactly as a code does, for the same time and from the same client address, and is audited as `STEP_UP_VERIFIED` or `STEP_UP_FAILED` with `passkey` as the target.

This is for the web UI only. REST, the CLI and MCP cannot run a passkey ceremony: a REST call that needs step-up takes a code in the `X-Ahem-Totp` header, as before, unless [passkey only](#passkey-only) is on. The consent page of an OAuth client opens in your browser, where a passkey step-up counts.

The pages that use a passkey are the only ones in the web UI that run a script, and Ahem serves it itself. They need JavaScript; without it, enter a code.

## Passkey only

Passkey only is a setting of your own account, off by default. With it on, Ahem no longer accepts a code from your authenticator app, so there is no code for a fake sign-in page to relay.

Turn it on under **Passkeys** on the **Security** page, with **Turn passkey only on**. It asks for a fresh second factor and needs:

- an enrolled authenticator app,
- at least one passkey that works on the current [passkey origin](#the-passkey-origin),
- at least one unused recovery code.

Try your passkey before you turn it on, and register a second one on another device if you can.

| With passkey only on | |
|----------------------|---|
| Sign in | A passkey or a recovery code |
| Confirm an action in the web UI, and the OAuth consent page | A passkey or a recovery code |
| A code from the authenticator app | Refused, and counted as a failed attempt at sign in and at confirming |
| A REST or CLI call that needs step-up (`X-Ahem-Totp`) | Refused with `403` `step-up-required`, with or without a code |
| API keys and OAuth tokens in calls that need no step-up | Unchanged |

Most of what needs step-up over REST is in the web UI too: publishing actions, accounts, developer apps, API keys, settings, your password, invitations and users. Rotating or migrating the [vault keys](/docs/self-hosting/vault-transit/) and ending another user's session are not: turn passkey only off, run the call, and turn it on again.

While it is on you cannot remove your last passkey that works on the current origin. Add another one first, or turn the setting off. **Turn passkey only off** asks for a fresh second factor. Turning it on or off signs out your other web sessions and is written to the audit log (`PASSKEY_ONLY_ENABLED`, `PASSKEY_ONLY_DISABLED`), both among the default [security alerts](/docs/self-hosting/security-alerts/).

It does not protect your password or your recovery codes, which can still be phished, nor a stolen session cookie. Nobody else can turn it on or off for you: there is no REST, CLI, MCP or administrator way.

## If you lose your passkeys

1. Sign in with your password and a **recovery code**. That also counts as a fresh second factor.
2. On **Security**, add a new passkey, or turn passkey only off.
3. Each recovery code works once, and the page shows how many are left. **Replace authenticator app** gives 10 new ones.

A changed or unset passkey origin has the same effect as a lost passkey, for every user of the server: no passkey works, and only recovery codes get in. Setting the old origin again brings the passkeys back. Ahem never turns passkey only off by itself.

With no working passkey and no recovery code left, there is no way in over HTTP. The person who runs the server turns the setting off in the database (replace `admin` with the user name). The authenticator app then works again:

```shell
docker compose -f deploy/compose.yaml exec postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -c "update app_user set passkey_only = false, session_version = session_version + 1 where username = 'admin';"
```

If the authenticator app is lost too, [reset the second factor in the database](/docs/self-hosting/#reset-the-second-factor), which also turns passkey only off.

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

A passkey belongs to the host name. If the host name of the origin changes, the passkeys registered under the old one no longer work. The **Security** page marks them, so that you can remove them. Turn [passkey only](#passkey-only) off before you change the name.
