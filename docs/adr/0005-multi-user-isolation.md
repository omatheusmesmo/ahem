# ADR 0005: Multi-user isolation

- Status: Accepted
- Date: 2026-12-21
- Decided by: Matheus Oliveira
- Updates: [ADR 0002: Platform terms](0002-platform-terms.md)
- Related: issues #85 (specification) and #143 (first part)

## Context

Ahem started as a single-operator service: one web user, global API keys, and no owner column on any table. Other people the operator trusts should be able to use one instance without seeing or changing each other's resources. There is no public sign-up and no SaaS offering.

## Decision

### Isolation model

- Every user-owned row carries `owner_user_id`. A repository method reachable from a request takes the owner id as an explicit parameter. A query across owners exists only for authentication and background work, and its name says so.
- A request for another user's row answers `404` with the same problem body as a missing row. It is never `403`.
- The acting user comes from the credential: the web session, the owner of the API key, or the owner of the OAuth grant. A request never names the user it acts for.

Delivery is in parts. Part 1 (issue #143) covers users, roles, invitations, API keys, OAuth grants and codes, and web sessions. Part 2 (issue #144) gives series, posts, publications, media, manual tasks and metrics an owner; the existing content goes to the bootstrap administrator. Part 3 (issue #145) gives social accounts, pending OAuth authorizations and credentials an owner; the existing ones go to the bootstrap administrator. Two users may connect the same account of a network: each has a row, and what protects the account at the network (daily publishing cap, one publication at a time, YouTube quota) counts both. A disconnect does not revoke the token at the network while another user holds the same account. An OAuth callback attaches the account to the user who started the flow; a different signed-in user is refused, and only an instance administrator may finish one without a session, so that nobody can send a link and receive another person's account. Until the developer apps of part 3 exist, only the instance administrator connects accounts.

A publication uses only the series, posts and media of its owner, and the publishing engine reads them as that owner. The instance webhook (`AHEM_NOTIFY_WEBHOOK_URL`) belongs to the operator, so it reports only publications of an instance administrator until users have their own.

`POST /api/v1/kits/import-path` and the Import page read one directory of the server, so they are for credentials of an instance administrator, and the content they import is the administrator's. Other users send the kit descriptor to `POST /api/v1/kits/import` after uploading their media. A directory per user was rejected: the server would have to manage who may write into each, and nobody but the operator has file access to it.

### Roles

Two things that are never mixed:

- The **role ceiling** of a user over their own resources: `reader`, `editor` or `approver`.
- The **instance role**: `USER` or `INSTANCE_ADMIN`. `INSTANCE_ADMIN` manages users and the instance and gives no access to another user's content through `/api/v1/*` or `/ui/*`.

The effective roles of a request are computed from the current state of the user every time:

- content roles are the intersection of what the credential carries and the ceiling;
- the identity role `instance-admin` is added when the owner is an `INSTANCE_ADMIN` and the credential carries `admin`. A web session carries everything, an API key only what it was created with, and an OAuth grant never carries `admin`.

Lowering a ceiling therefore takes effect on the next request without rewriting keys or tokens. Disabling a user takes effect on the next request too, and also revokes their credentials (see Disabling). `admin` remains the name of an API key role, so existing keys keep working, but no route is guarded by it: routes are guarded by `reader`, `editor`, `approver` or `instance-admin`.

Instance administration covers users, invitations, the audit log, the vault, the lock down, the connection of the shared social accounts and the test clock. The connection of accounts moves to their owners when accounts have owners.

A route that changes a user never changes the instance role. There is one `INSTANCE_ADMIN`, the bootstrap administrator, and an invitation cannot create another. The last active `INSTANCE_ADMIN` cannot be disabled.

### API keys

- A key belongs to one user. A new key never carries a role the calling credential does not have, so a key cannot mint a stronger one. `admin` can be given only by a credential that already holds `instance-admin`.
- For the administrator's own account nothing changes: only an `admin` key manages keys.
- A `USER` manages their own keys with any of their credentials, and creating or revoking a key needs a fresh TOTP code, so that a leaked key cannot create a lasting copy of itself.

### Users and the bootstrap administrator

- The row that exists today becomes the bootstrap `INSTANCE_ADMIN` with the `approver` ceiling.
- A deployment can hold API keys and no user at all (a bootstrap API key with no admin password). The migration then creates the bootstrap administrator with an unusable password hash, and the next start with `ahem.admin.password-hash` sets it. Every existing API key, grant and code is given to the bootstrap administrator before `owner_user_id` becomes `NOT NULL`.
- The e-mail address is unique without regard to case, through a unique index on `lower(email)`. This keeps the address as typed, needs no extra column to keep in step and no `citext` extension (the database image is plain `postgres:18`). It is nullable because the bootstrap row has none. `ahem.admin.email` fills it at start when it is empty. Every invited user has one.
- User names are unique without regard to case as well, so that `Admin` cannot sit next to `admin`.

### Invitations

- Only an `INSTANCE_ADMIN` creates them, for one e-mail address and one role ceiling. Ahem sends no e-mail: the response carries the link once.
- The token is 256 random bits, stored as a SHA-256, single use and expiring (`ahem.invitations.ttl`). A conditional update makes sure that one acceptance wins.
- Accepting is a web flow: user name and password (the policy of #110), then TOTP enrolment. The account is created only when the code is confirmed, so no account exists before acceptance and none is ever active without a second factor. Until then the pending data lives in an encrypted cookie.
- While `ahem.security.totp.required` is on (the default), an administrator without a second factor cannot create an invitation. API keys work without one, so a leaked `admin` key of an administrator who never signed in to the web UI could otherwise create an account that survives the revocation of the key. With the setting off the operator has opted out, and nothing is asked.
- A new invitation for an address revokes the earlier pending one. The lock down revokes all pending invitations.

### Disabling

Disabling is how a compromised or departed user is cut off, so it revokes, in one transaction with the status change: every web session, API key, OAuth grant with its access and refresh tokens, pending authorization code, and pending invitation the user created. The audit event records how many of each. Enabling restores sign-in only: nothing revoked comes back, and the user creates new keys and grants. An anonymous caller learns nothing: the sign-in answers like a wrong password and costs the same.

The user row is locked while this runs, and whatever issues a key, code or token reads that row with a shared lock, so a credential issued at the same moment is either refused or revoked with the rest.

Publications of a disabled user wait (issue #146): the dispatcher claims nothing of theirs and their metrics are not collected. Tokens are still refreshed. After enabling, a publication past the maximum lateness needs attention and is not sent late. Nothing is cancelled, so disabling stays reversible.

The password and the second factor do not change. If they are compromised, keep the user disabled: there is no administrator reset of them yet.

### Developer apps per network

From the second comment on #85. There is one switch per network, `ahem.networks.<network>.shared-app.enabled` (default `false`), which part 3 implements.

| Network | Mode | Reason |
| --- | --- | --- |
| X | Own app per user, always | Pay per use bills the app owner, the declared use case of the instance app is single-owner (ADR 0002), and apps are reported to be suspended together with their owning account. |
| YouTube | Own Google Cloud project per user, always | A Personal project is limited to its creator's account, an External project in Testing has 7-day refresh tokens and 100 test users, the scopes need verification to leave Testing, and the upload quota is per project. |
| Instagram | Own Meta app per user (default) | A shared app works only by adding every user as a tester of an app in development mode, a grey area in the Meta Platform Terms. Third-party accounts otherwise need App Review and Business Verification. |
| LinkedIn | Shared instance app allowed | The self-serve Share on LinkedIn program is meant for apps used by many members. |

Startup rejects a shared app for X and YouTube. Each user sets their own X budget, because X bills each of them directly.

Before the first other user connects through a shared LinkedIn app, its description in the developer portal has to stop saying "personal use", and LinkedIn API Terms Sec 7.1.d (report a security incident within 24 hours) covers other members' data too.

**Added on 2026-12-22.** LinkedIn API Terms of Use section 2.2 says "do not require your Users to obtain their own Access Credentials to use your Application" (https://www.linkedin.com/legal/l/api-terms-of-use, last revised 2022-12-13, checked 2026-12-22, Confirmed). It supports the shared instance app for invited users. How it applies to self-hosted operators who each register an app is not stated anywhere (Unconfirmed). The question it raises: with the shared LinkedIn app off, which is the default, an invited user would have to register their own app. The decision above stands until the live tests of ADR 0008 or a later ADR change it. See [ADR 0008](0008-connecting-accounts.md).

### Background jobs

Users take turns in the dispatcher: each with due work gets a slot before anyone gets a second one, the one served longest ago first (`dispatch_turn`), and one tick claims at most `ahem.scheduler.per-owner-batch-size` publications of a user. Metrics collection takes turns the same way within its batch. Publishing has one circuit breaker per user and network, so that the failing app or account of one user does not stop the others, and a token or key that cannot be read skips that account only.

### Deletion

Deleting a user is resumable: the status `DELETING` cuts them off and cannot be reverted, each phase (accounts, media, rows) can run again, and the user row goes last, in the same transaction as the rest of their rows. Content is removed, not only cancelled: publications, series, posts, tasks, manual metrics and media. Audit events have no foreign key and stay. Retention (#105) and lock down (#114) need no change: retention removes rows by age regardless of the owner, and the lock down is an instance switch that stops everybody.

## Consequences

- ADR 0002 no longer scopes Ahem to the maintainer's own accounts only: see the update in that document.
- Every request with a credential reads the user row. The table is small and the read is by primary key.
- A new owned table needs an owner column, owner-scoped repository methods and a cross-user test.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Row-level security in PostgreSQL | Would need the acting user set on every connection from a pool, and background jobs would need a bypass role. The explicit owner parameter is visible in the code and testable. |
| Roles copied onto keys at creation | Lowering a ceiling would leave old keys stronger than their owner. |
| Pending user rows before acceptance | The specification says no account exists before acceptance, and it would put a third status in every query. |
