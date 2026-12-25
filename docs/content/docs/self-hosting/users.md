---
title: Users and invitations
description: Invite people you trust, choose what they may do, and disable them.
---

One Ahem instance can have several users. There is no public sign-up and Ahem sends no e-mail: an administrator creates an invitation and passes the link along. [Letting other people use your instance](/docs/self-hosting/other-people/) has the steps and what changes for you, and [Connect your accounts as an invited user](/docs/networks/invited-users/) is the page to send them.

## TL;DR

1. Set `AHEM_PUBLIC_BASE_URL`: the invitation link is built from it.
2. Enrol a second factor in the web UI, if you have not.
3. Open **Users**, enter the e-mail address and the role, and choose **Create invitation**.
4. Copy the link and send it to the person. It is shown once.
5. To set [limits](#limits) or change a role, open the user on the **Users** page.
6. To cut somebody off, [disable](#disable) or [delete](#delete) them there.

**Read this first.** Series, posts, publications, media, tasks and metrics belong to one user, and nobody else can see or change them, the administrator included (through the application; whoever runs the server can read its database and files). **Social accounts have an owner too**: nobody else sees them or publishes to them. Users with the `approver` role connect their own, through a developer app of their own (below). Publications they had approved for a shared account are not sent: they move to needs attention.

The daily publishing limit and the YouTube quota belong to the account at the network, so they are shared by users who connected the same one. Each user has their own X budget and their own notification webhook (below).

Disconnecting an account deletes its tokens and the metrics read from the network. Publications that used it stay in your history, without the handle of the account. On LinkedIn they also lose their URN and permalink, as LinkedIn requires. The daily limit and the YouTube quota already used still count if you connect the account again.

## Your budget and webhook

`PUT /api/v1/me/settings` (`approver`, with `X-Ahem-Totp`) replaces your settings: `xMonthlyBudgetUsd`, `webhookUrl` and `webhookSecret`. A value you leave out is removed. `GET` shows the budget and whether a webhook is set, never its address. Without a budget of your own, the instance one (`AHEM_NETWORKS_X_MONTHLY_BUDGET`) applies to your spend alone. Your webhook reports your publications and must be a public `https` address, except the administrator's. The instance webhook keeps the security alerts, and the administrator's publications while they set none of their own.

The **Settings** page of the web UI does the same one value at a time, shows your usage against your limits and changes your password. Changing anything there needs a fresh second factor.

## Developer apps

Each user can register their own developer app for a network, on the Accounts page or with the API (`approver` role, and the `X-Ahem-Totp` header):

```bash
curl -X PUT http://127.0.0.1:8080/api/v1/me/network-apps/x \
  -H "Authorization: Bearer $AHEM_API_KEY" -H "X-Ahem-Totp: 123456" \
  -H "Content-Type: application/json" -d '{"clientId":"...","clientSecret":"..."}'
```

The redirect URL to register at the network is `<AHEM_PUBLIC_BASE_URL>/oauth/callback/<network>`. The secret is stored encrypted and is never shown again. `GET /api/v1/me/network-apps` lists your apps and `DELETE` removes one; disconnect its accounts first. Your own app never asks LinkedIn for the analytics permission. Users other than the administrator must use the web UI on the same host as `AHEM_PUBLIC_BASE_URL`, because finishing a connection needs their session.

The app configured in the environment serves the administrator. `AHEM_NETWORKS_<NETWORK>_SHARED_APP_ENABLED=true` offers it to the other users too. X and YouTube refuse to start with it: every user brings their own app. Think twice before sharing an Instagram app, which is meant for the accounts of its owner. Before anyone else connects through a shared LinkedIn app, change its description in the LinkedIn developer portal so it no longer says it is for personal use. You remain responsible for that app, including the 24 hour incident report of the LinkedIn API Terms (section 7.1.d).

## Two kinds of role

- The **role** of a user over their own resources: `reader`, `editor` or `approver`. It is a ceiling: no web session, API key or OAuth grant of the user can do more. An `editor` drafts and schedules, only an `approver` approves and publishes.
- The **instance role**: `USER` or `INSTANCE_ADMIN`. The administrator manages users and the instance (audit log, vault, lock down) and gets no access to what belongs to other users. With a database role that is not a superuser, PostgreSQL enforces the same separation a second time: see [Row level security between users](/docs/self-hosting/database-roles/#row-level-security-between-users).

The account you had before users existed is the administrator, with the `approver` role. There is exactly one administrator.

Lowering a role or disabling a user takes effect on the next request. Lowering a role changes no stored API key or token; disabling revokes them.

## Invite somebody

In the web UI open **Users**, enter the e-mail address and the role, and copy the link. It is shown once, works once and expires after seven days (`AHEM_INVITATIONS_TTL`). Set `AHEM_PUBLIC_BASE_URL` first: the link is built from it. A new invitation for the same address revokes the earlier one.

The person opens the link, chooses a user name and a password (at least 20 characters), and enrols an authenticator app. The account exists only after the code is confirmed. Ten recovery codes are shown once. After the first sign-in the dashboard shows the next steps (connect an account, create an API key) until an account is connected.

Unless you turned `AHEM_SECURITY_TOTP_REQUIRED` off, you need a second factor before you can invite anyone. If you only used the API so far, sign in to the web UI once and enrol TOTP. Until then the API answers `403` with `urn:ahem:problem:second-factor-required`.

With the API, using an `admin` key and the `X-Ahem-Totp` header:

```shell
curl -X POST http://127.0.0.1:8080/api/v1/admin/invitations \
  -H "Authorization: Bearer $ADMIN_KEY" \
  -H "X-Ahem-Totp: 123456" \
  -H "Content-Type: application/json" \
  -d '{"email":"friend@example.org","role":"editor"}'
```

| Request | Does |
| --- | --- |
| `GET /api/v1/admin/invitations` | Lists invitations and their state. |
| `DELETE /api/v1/admin/invitations/{id}` | Revokes a pending one. |
| `GET /api/v1/admin/users`, `GET /api/v1/admin/users/{id}` | Lists or reads users. |
| `PUT /api/v1/admin/users/{id}/role-ceiling` | Changes the role: `{"role":"reader"}`. |
| `POST /api/v1/admin/users/{id}/disable` and `/enable` | Disables or enables a user. |

## API keys and OAuth for users

A user signs in from an MCP client or `ahem auth login` and gets an OAuth token with at most their role. With it they can manage their own API keys over `/api/v1/api-keys`. Creating or revoking a key needs a fresh `X-Ahem-Totp` code, and a key never carries more than the credential that creates it. The administrator's keys are managed with an `admin` key, as before.

Every user [changes their password](#change-your-password) themselves, and reads their own profile with `GET /api/v1/me`. The second factor and "sign out everywhere" are under **Security** in the web UI. API keys are created and revoked, and OAuth grants revoked, under **Access**, with a fresh second factor.

## Change your password

In the web UI open **Settings** and find **Password**. Verify your second factor when asked, give the current password and the new one twice, and press **Change password**. The new password follows the rules of the server (at least 20 characters by default, `AHEM_SECURITY_PASSWORD_MIN_LENGTH`).

Every web session of yours ends, this one too, so sign in again. API keys and OAuth grants keep working: revoke those you no longer trust under **Access**. After too many wrong current passwords (`AHEM_SECURITY_LOCKOUT_MAX_ATTEMPTS`) the change is refused for `AHEM_SECURITY_LOCKOUT_DURATION`. The audit log records `PASSWORD_CHANGED` and `PASSWORD_CHANGE_FAILED`.

With the API, `PUT /api/v1/me/password` takes `currentPassword` and `newPassword`, with a TOTP code in `X-Ahem-Totp`.

## Disable

Disabling ends the web sessions and revokes the API keys, OAuth grants, tokens and pending authorization codes of the user, their approved sign-ins from another device, and the pending invitations they created, at once. The audit log records how many of each. Enabling lets the user sign in again and brings nothing else back: they create new keys and authorize their clients again. The last active administrator cannot be disabled. A [lock down](/docs/self-hosting/compromised/) revokes pending invitations and, while it lasts, refuses new invitations, new API keys, enabling a user and raising a role.

Disabling does not change the password or the second factor, and Ahem cannot reset them for another user yet. If somebody else may hold them, leave the user disabled.

### What waits, and what to review

While a user is disabled, their publications and the collection of their metrics wait. Their tokens are still refreshed, so that enabling them does not mean connecting every account again. After you enable them, a publication that is more than `ahem.scheduler.max-lateness` (2 hours) past its time goes to needs attention instead of being sent.

**Approvals by them stay.** A user with the `approver` role approves their own publications, and those are the ones that wait. If the account was compromised, review them before you enable it again.

The audit log says who approved: look for `PUBLICATION_APPROVED` (one publication, in `target`) and `PUBLICATION_BULK_APPROVED` (only a count) with the user's id in `actorUserId`, from `GET /api/v1/admin/audit`. There is no filter parameter, so page through the log and filter the result. Entries older than the audit retention (`AHEM_RETENTION_AUDIT_EVENTS`) are gone. A [lock down](/docs/self-hosting/compromised/) pauses all publishing while you look.

## Limits

Every user, the administrator included, has three limits. The instance sets the default and the most an administrator can give:

| Limit | Variables (default, maximum) | Refused with |
| --- | --- | --- |
| Stored media bytes, variants included, files removed by the [media cleanup](/docs/self-hosting/#media-cleanup) excluded | `AHEM_LIMITS_MEDIA_BYTES` (`5G`), `AHEM_LIMITS_MAX_MEDIA_BYTES` (`200G`) | `413` on upload and kit import |
| Connected accounts | `AHEM_LIMITS_ACCOUNTS` (`10`), `AHEM_LIMITS_MAX_ACCOUNTS` (`100`) | `409` on connect. Reconnecting one is always possible |
| Publications scheduled per UTC day | `AHEM_LIMITS_PUBLICATIONS_PER_DAY` (`50`), `AHEM_LIMITS_MAX_PUBLICATIONS_PER_DAY` (`500`) | `409` on schedule, approve, publish now, retry and kit import |

All media shares one volume with whatever else is on it, so keep the sum of the limits of all users below its size.

**Before upgrading**, if a user already has more than 5G of media, raise `AHEM_LIMITS_MEDIA_BYTES`, or their uploads are refused.

A limit only refuses new work. Nothing that is stored, connected or scheduled is removed or held back when you lower it. The Compose file passes these variables to the server: set them in `deploy/.env`.

`GET /api/v1/admin/users/usage` and the Users page show counts and bytes per user, never content. On the Users page, open a user to set their limits (media in MiB) or change their role. The **Instance** page shows the settings the server runs with. `PUT /api/v1/admin/users/{id}/limits` with a fresh `X-Ahem-Totp` sets `mediaBytes`, `accounts` and `publicationsPerDay` for one user. A value you leave out goes back to the default.

## Delete

Deleting is for good and needs a fresh TOTP code (`DELETE /api/v1/admin/users/{id}`, `ahem admin users delete`, or **Delete** on the Users page). You cannot delete your own user, so the administrator stays.

At once the user is cut off as by disabling, and their scheduled and approved publications are cancelled. Then, for every connected account, the token is revoked where the network supports it and the credentials, profile and metrics are removed, followed by their series, posts, publications, tasks, developer apps, settings, media directory and finally the user. Audit events stay, with the user id. What was already published stays at the network.

`204` means done. `202` means that something kept it from finishing, such as a publication being sent or an unavailable vault: the server retries every `ahem.users.deletion-retry-every` (1 minute), also after a restart, and repeating the request retries at once.

- A token that the network does not accept for revocation, or that can no longer be decrypted, is removed without being revoked. So is a token whose vault key is still unavailable `ahem.users.deletion-revocation-deadline` (24 hours) after the request. The audit log then has `USER_DELETION_REVOCATION_SKIPPED`: check the connected apps in the account at the network.
- The token is not revoked while another user holds the same account through the instance app, because that would end their grant too.
- Back-ups taken before the deletion still hold the data.

## Upgrading

Media files move from `<media root>/ab/cd/<hash>` to `<media root>/<user id>/ab/cd/<hash>` on the first start. Each file is copied, the copy is checked against its hash, the database is updated and only then is the old file deleted, so a restart in the middle simply continues. The start takes as long as copying the library and needs free space for the largest file. A file that is missing or damaged is left where it is and logged as a warning. Public media links issued before the upgrade stop working. Instagram links live up to 25 hours, so let Instagram publications that are in `PUBLISHING` finish before you upgrade: one whose media Instagram still has to fetch fails and has to be retried.

The content that exists when you upgrade goes to the administrator, including anything that invited users created before content had owners. Going back to an earlier version needs the backup: the older server cannot write to the new tables.

Importing a kit from the server directory (`POST /api/v1/kits/import-path` and the Import page) is for the administrator. Other users upload their media and send the kit descriptor to `POST /api/v1/kits/import`.

The migration gives every existing API key, OAuth grant and authorization code to the administrator. A server that had API keys but no admin password gets an administrator without a password; set `AHEM_ADMIN_PASSWORD_HASH` and restart to sign in. `AHEM_ADMIN_EMAIL` stores an e-mail address for the administrator.

Server-side web sessions sign every web user out once on upgrade: see [Web sessions](/docs/self-hosting/#web-sessions).

Back up the database before upgrading.
