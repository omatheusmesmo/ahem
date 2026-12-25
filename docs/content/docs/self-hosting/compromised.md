---
title: If you think you were compromised
description: Lock Ahem down, check what happened, and get back to publishing.
---

Use this when a session, an API key or an agent may be in someone else's hands. A lock down stops the damage in one step. It does not tell you what happened, and it does not undo what was already published.

## TL;DR

1. Lock down: **Security**, then **Lock down**, or run `ahem lockdown` with an admin key.
2. Read the [audit log](/docs/self-hosting/security-alerts/) for actions you did not take.
3. Revoke unknown API keys on **Access** and unknown passkeys on **Security**.
4. Change your password and enrol your authenticator again if somebody else may know them.
5. Look through the publications approved for a later time.
6. Lift the lock down in the web UI: **Security**, then **Lock down**.

## 1. Lock down

Pick whichever is closest:

- Web UI: **Security**, then **Lock down**.
- Command line, with an admin key: `ahem lockdown`
- REST, with an admin key: `POST /api/v1/admin/lockdown` with `{"revokeApiKeys": false}`

It does all of this in one database transaction:

- Publishing is paused. Publish now and retry answer `409` with the problem `urn:ahem:problem:lockdown-active`.
- No new access is given. Creating an API key, inviting a user, enabling a user and raising a user's role answer `409` with the same problem over REST, and `ahem keys create` reports it. Revoking a key, disabling a user and lowering a role still work.
- Every web session ends, including the one you used.
- Every OAuth grant, access token, refresh token and pending authorization code of Ahem's own authorization server is revoked, and every sign-in from another device that is still open is denied. MCP clients and `ahem auth login` have to authorize again after you lift the lock down.
- Every pending invitation is revoked.
- No API key can be created on the **Access** page until you lift it.
- API keys are kept, unless you tick **Also revoke every API key** (web UI) or pass `--revoke-keys` (CLI) or `"revokeApiKeys": true` (REST). Revoking a key cannot be undone. From the CLI and REST the key making the call survives. From the web UI no key does.

No new request to a network is started once the lock down is committed. A request that was already being sent may still finish, one per publication being published at that moment, so check the networks themselves.

The state is stored in the database and survives a restart. Readiness stays `UP`. The dashboard shows it, as do `ahem lockdown --status`, `GET /api/v1/admin/lockdown` and the MCP tool `get_lockdown_status`. Agents can read it and cannot change it.

## 2. Check

- Read the [audit log](/docs/self-hosting/security-alerts/) for actions you did not take.
- Revoke the API keys you do not recognise on the **Access** page.
- Remove the [passkeys](/docs/self-hosting/passkeys/#add-or-remove-a-passkey) you do not recognise on the **Security** page. A lock down keeps them.
- [Change your password](/docs/self-hosting/users/#change-your-password) and enrol your authenticator again if either may be known to someone else. Editing `AHEM_ADMIN_PASSWORD_HASH` changes nothing after the first start. Replace the client secrets of the networks and reconnect the accounts if the server itself may have been reached.
- Look through the publications that are approved for a later time. A lock down does not take their approval back.

## 3. Lift

Only the web UI can lift a lock down: there is no REST, CLI or MCP way. Sign in again with your password and second factor, open **Security**, then **Lock down**. If the sign-in is older than the step-up window (`ahem.security.step-up.max-age`), verify your code again. An account without a second factor has to enrol one first.

Publications whose time has passed are not sent in a burst. Each approved one goes back to scheduled with the reason on its page: approve it again or set a new time. One that was in the middle of being published goes to needs attention: check what already went out on the network before you retry it. Publications approved for a later time go out at that time.

Approvals given during a lock down do not count for anything whose time had already passed when you lifted it.

If the lock down revoked every admin API key, lifting it creates one named `recovery-after-lockdown` and shows it once. If you lose it, lock down again with the keys revoked and lift it.

Entering and lifting are audit events and [security alerts](/docs/self-hosting/security-alerts/): `LOCKDOWN_ENTERED` and `LOCKDOWN_LIFTED`.
