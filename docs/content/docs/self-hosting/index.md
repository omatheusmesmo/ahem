---
title: Self-hosting
description: Running Ahem on your own hardware.
---

Ahem runs as a native executable in a container alongside PostgreSQL 18. It is sized for an Orange Pi 5 (`linux/arm64`, 8 GB RAM) that also hosts other services, and it runs just as well on `linux/amd64`.

## TL;DR

1. On Linux, run `curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash`, or do [Step 1](#step-1-copy-the-environment-file) and [Step 2](#step-2-generate-secrets-and-vault-keys) by hand.
2. Set `AHEM_PUBLIC_BASE_URL` in your `.env` file to the address you open Ahem at.
3. Start the stack: `docker compose -f deploy/compose.yaml up -d` (after the installer: `docker compose up -d` inside `~/ahem`).
4. Check readiness: `docker compose -f deploy/compose.yaml exec ahem /work/healthcheck && echo ready` (after the installer, without `-f deploy/compose.yaml`).
5. [Create your own API keys](#step-4-create-api-keys-and-retire-the-bootstrap-key), then revoke the bootstrap key.
6. [Back up](#backups-and-restore) the database, the `/data` volume and your secrets together.

If you plan to connect Instagram, or you need OAuth callbacks reachable from outside your LAN, also read [Public access](/docs/self-hosting/public-access/). For developer app setup on each social network, see [Networks](/docs/networks/).

## Prerequisites

- Docker with Docker Compose (or Podman Compose).
- PostgreSQL 18 (provided by `deploy/compose.yaml`, no separate install needed).
- `openssl` for generating random secrets, and the `ahem` CLI for your host (see [Get the ahem CLI](#get-the-ahem-cli)) for generating the web UI password hash with `ahem admin hash-password`.
- Outbound HTTPS access to the social network APIs you enable.
- An HTTPS origin (reverse proxy or outbound tunnel such as Cloudflare Tunnel) exposing only `/oauth/callback/` and `/public/media/` when connecting external accounts or publishing to Instagram.

If you build the container image from source instead of pulling a prebuilt image, you need a machine with enough RAM for a Mandrel native build. Do not run the native build on the Orange Pi 5 itself. Cross-build for arm64 from a larger host:

```shell
docker buildx build --platform linux/arm64 -t ahem:dev-arm64 --load .
```

## Reference deployment (Orange Pi 5, arm64, 8 GB RAM)

`deploy/compose.yaml` sets explicit memory limits and conservative PostgreSQL settings so Ahem leaves room for other services on the board:

| Service | Container memory limit | Key settings |
| --- | --- | --- |
| `ahem` | `512m` | `-Xmx256m` (`AHEM_MAX_HEAP`), JDBC pool max `8`, bound to `127.0.0.1:8080` by default |
| `postgres` | `512m` | `postgres:18`, `shared_buffers=128MB`, `max_connections=20`, `work_mem=4MB`, `maintenance_work_mem=32MB`, `effective_cache_size=256MB` |

A native executable sizes its heap from the host memory it sees unless told otherwise, so `AHEM_MAX_HEAP` is passed explicitly as the container command (`-Xmx256m`).

PostgreSQL sits on an internal Compose network with no route out, and only `ahem` can open connections to the outside. To also keep the server away from your home network, add the firewall rules in [Network isolation](/docs/self-hosting/network-isolation/), which also lists every outbound destination. If you run an earlier stack, read [Upgrading an existing stack](/docs/self-hosting/network-isolation/#upgrading-an-existing-stack).

### Footprint

CI checks these budgets on `ubuntu-24.04-arm` (`aarch64`) on every code change with [`scripts/footprint.sh`](https://github.com/omatheusmesmo/ahem/blob/main/scripts/footprint.sh):

| Measure | Budget | Note |
| --- | --- | --- |
| Native container image (`ahem-server`) | <= 320 MiB | Native executable, the UBI 10 libraries it loads, AWT, FreeType and fonts |
| Process start to first ready answer of management `/q/health/ready` | <= 10 s | Includes database migrations and bootstrap, not container creation |
| Idle resident memory (`ahem-server`, VmRSS) | <= 256 MiB | Container cap: 512 MiB (`-Xmx256m`) |
| Stack resident memory (`ahem-server` and PostgreSQL 18, including a 300 MiB upload) | <= 1024 MiB | Upload temporary files are cleaned automatically |

To measure the published image on your own board (needs only `docker`, `curl` and a POSIX `sh`), run the script from a checkout:

```shell
scripts/footprint.sh ghcr.io/omatheusmesmo/ahem:0.1.0
```

Set `AHEM_FOOTPRINT_UPLOAD_TEST=true` to include the 300 MiB streaming upload and the temporary file check, or `AHEM_JVM_IMAGE=<image>` to add a comparison with a JVM image.

### Storage and volumes

`deploy/compose.yaml` defines two named volumes:

- `ahem-data` mounted at `/data`: holds content-addressed media under `/data/media` (`<user id>/ab/cd/<sha256>`), temporary multipart uploads under `/data/media/.uploads`, and optional kit directories under `/data/kits`.
- `ahem-postgres` mounted at `/var/lib/postgresql`: holds the PostgreSQL 18 data directory.

On a single-board computer with small eMMC or SD storage, bind-mount `/data` (or configure Docker's data root) onto an SSD or NVMe drive. Large video uploads and multipart staging files are streamed from disk, so keeping `/data` off slow flash avoids wear and out-of-space failures.

## One-command install

On Linux, `deploy/install.sh` does steps 1 and 2 below. Read [the script](https://github.com/omatheusmesmo/ahem/blob/main/deploy/install.sh) before you pipe it into a shell.

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash
```

It needs Docker with Docker Compose v2, `curl` and `openssl`, and it:

- copies the Compose files, the database role script and `.env.example` into `~/ahem` (`AHEM_HOME` names another directory, `AHEM_REF` another branch or tag).
- writes `~/ahem/.env` with mode `600`: new database, session, vault and media signing secrets, a bootstrap API key and the hash of the administrator password, which it asks for twice. None of them is printed, and the password itself is not stored.
- hashes the password with the `ahem` CLI. Without one on the `PATH` it downloads the CLI into a temporary directory, which needs `python3`, and removes it afterwards.
- prints how to start the stack. To start it at once, end the command with `| bash -s -- --start`.

Without a terminal, set `AHEM_ADMIN_PASSWORD_FILE` to a file that holds the password, on the `bash` side of the pipe.

Running it again replaces the Compose files and `.env.example` with those of the chosen ref and leaves `.env` as it is, so keep your own changes in an override file. It refuses to write a new `.env` while the database volume of an earlier installation exists.

With this install, run the `docker compose` commands of these pages inside `~/ahem`, without `-f deploy/compose.yaml`. Steps 3 and 4 apply as written otherwise. `AHEM_PUBLIC_BASE_URL` stays `http://localhost:8080` until you edit `.env`.

## Step 1: Copy the environment file

Copy `deploy/.env.example` to `deploy/.env`. The `.env` file is ignored by git and must never be committed.

```shell
cp deploy/.env.example deploy/.env
```

## Step 2: Generate secrets and vault keys

Generate each required secret separately and paste the values into `deploy/.env`:

```shell
# Database owner password
openssl rand -base64 32

# Database runtime role password
openssl rand -base64 32

# Bootstrap admin API key (must start with ahm_)
echo "ahm_$(openssl rand -base64 32 | tr '+/' '-_' | tr -d '=')"

# Web UI session cookie encryption key
openssl rand -base64 32

# Vault encryption key version 1 (32 random bytes, base64)
openssl rand -base64 32

# Public media URL HMAC signing key
openssl rand -base64 32
```

Generate the Argon2id hash (256-bit output, OWASP / post-quantum baseline) for the administrator account (`AHEM_ADMIN_USERNAME`, default `admin`). The `ahem` CLI runs on the host without a server or an API key:

```shell
ahem admin hash-password --username admin
```

It asks for the password twice without echo and prints the hash. The password must have at least 20 characters and at most 128, and it must not be the user name. Those are the server's rules: the server refuses to start with `AHEM_SECURITY_PASSWORD_MIN_LENGTH` below 20. From a script, pipe the password in with `--stdin` (one line, read from a file or a password manager, never typed on the command line where it stays in the shell history):

```shell
ahem admin hash-password --stdin --username admin < password.txt
```

Add `--min-length` to require more than 20 characters. The command never prints the password and it never writes files.

Keep single quotes around `AHEM_ADMIN_PASSWORD_HASH` in `deploy/.env` because Argon2id PHC hashes contain `$` characters:

```dotenv
AHEM_ADMIN_USERNAME=admin
AHEM_ADMIN_PASSWORD_HASH='$argon2id$v=19$m=19456,t=2,p=1$...'
```

While `AHEM_ADMIN_PASSWORD_HASH` is empty, nobody can sign in to `/ui/`.

> Back up `AHEM_VAULT_KEYS_1` (and any newer vault key version) outside the host. Account OAuth tokens are encrypted at rest with AES-256-GCM using these keys. Losing the active key means reconnecting every social account.

## Which address each network needs

Ahem has two addresses. `AHEM_PUBLIC_BASE_URL` is where you open it: the network sends your browser back there after you authorize, and the network's servers do not call it. `AHEM_PUBLIC_MEDIA_BASE_URL` is where Instagram downloads your images and videos from; unset, it is the same address.

| Network | Callback address | Public media address |
| --- | --- | --- |
| X | `https`, or `http` on the same machine at `127.0.0.1` | Not needed |
| LinkedIn | `https` | Not needed |
| YouTube | `https` with a host name, or `http` on the same machine | Not needed |
| Instagram (login flow) | `https` | Public `https`, reachable from the internet |

A private network name such as a Tailscale HTTPS name (`https://<machine>.<tailnet>.ts.net`) was accepted by LinkedIn in a test on 2026-12-22 ([ADR 0008](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0008-connecting-accounts.md)). For X and YouTube it is not tested: Google's written rules allow it, and the X pages neither allow nor forbid it. So a private network is confirmed to be enough only for LinkedIn so far.

## Step 3: Start the stack

Edit `deploy/.env` with at least these required values:

- `POSTGRES_PASSWORD`
- `AHEM_DB_RUNTIME_PASSWORD` (the password of the role the server connects with, see [Database roles](/docs/self-hosting/database-roles/))
- `AHEM_BOOTSTRAP_API_KEY`
- `AHEM_ADMIN_PASSWORD_HASH`
- `AHEM_SESSION_ENCRYPTION_KEY`
- `AHEM_VAULT_KEYS_1`
- `AHEM_PUBLIC_MEDIA_SIGNING_KEY`
- `AHEM_PUBLIC_BASE_URL`

Then start Ahem and PostgreSQL:

```shell
docker compose -f deploy/compose.yaml up -d
```

Flyway runs database migrations automatically at startup. Check readiness:

```shell
docker compose -f deploy/compose.yaml exec ahem /work/healthcheck && echo ready
```

Health is served on the management interface (`127.0.0.1:9000` inside the container), not on the public port. The container image has no shell, so its health check is a small program, `/work/healthcheck`, that probes that address. See [Hardening](/docs/self-hosting/hardening/) for what else the stack locks down. The management port is never published: do not route it through a reverse proxy or a tunnel.

Verify the API with your bootstrap key:

```shell
curl -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" http://127.0.0.1:8080/api/v1/info
```

## Step 4: Create API keys and retire the bootstrap key

`AHEM_BOOTSTRAP_API_KEY` is registered with the `admin` role only when the server starts and has no API keys yet. Use it to create dedicated keys for humans and agents, then revoke it and remove it from `deploy/.env`.

Key roles are `reader`, `editor`, `approver`, and `admin`, each including the permissions of the previous ones. `admin` on a key of the instance administrator also allows administration. A key never carries more than its owner's role. See [Users and invitations](/docs/self-hosting/users/). Give AI agents at most an `editor` key so they can draft and schedule while a human keeps final approval.

```shell
# Create an editor key for an agent or script
curl -X POST http://127.0.0.1:8080/api/v1/api-keys \
  -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name":"agent-editor","roles":["editor"]}'

# Create an admin key for your own CLI or administration tasks
curl -X POST http://127.0.0.1:8080/api/v1/api-keys \
  -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name":"maintainer-admin","roles":["admin"]}'
```

The secret (`ahm_...`) is returned only once in the creation response. Ahem stores only its SHA-256 hash.

List existing keys to find the bootstrap key ID, then revoke it using your new admin key:

```shell
curl -H "Authorization: Bearer $NEW_ADMIN_KEY" http://127.0.0.1:8080/api/v1/api-keys
curl -X DELETE -H "Authorization: Bearer $NEW_ADMIN_KEY" http://127.0.0.1:8080/api/v1/api-keys/<bootstrap-key-id>
```

Finally, clear `AHEM_BOOTSTRAP_API_KEY=` in `deploy/.env`. Until you do, the server logs a warning at startup and the readiness check reports it, because the key is still active next to the other keys.

## Access model

Ahem separates authentication mechanisms by path:

- These paths, and no others, are reachable without credentials:

  | Paths | What they are |
  |---|---|
  | `/oauth/callback/*` | Where a social network sends the browser back after you authorize |
  | `/public/media/*` | Signed, expiring media links that Instagram downloads |
  | `/public/uploads/*` | Signed, expiring links that take one file an agent [uploads over MCP](/docs/mcp/#upload-media) |
  | `/.well-known/oauth-authorization-server`, `/oauth/register`, `/oauth/token`, `/oauth/revoke`, `/oauth/device_authorization` | Metadata and endpoints of the built-in OAuth server, for CLI and MCP clients |
  | `/ui/login`, `/ui/login.html`, `/ui/login/totp`, `/ui/j_security_check`, `/ui/session-expired` | Sign-in |
  | `/ui/invitation`, `/ui/invitation/confirm` | Accepting an [invitation](/docs/self-hosting/users/) |
  | `/ui/assets/*`, `/_static/*` | Style sheets, fonts, images and scripts of those pages |
  | `/` | The bare address, which only redirects a browser to the web UI |

  Anonymous requests are still rate limited on the sensitive ones: see [Rate limits](/docs/self-hosting/public-access/#rate-limits).
- `/api/*` and `/q/openapi` accept only a bearer token: an API key (`Authorization: Bearer ahm_...`) or an access token of the built-in OAuth server. The server has no `/mcp`: that path belongs to the separate [MCP server](#run-the-mcp-server), which takes the same credentials.
- `/ui/*` and the OAuth consent page `/oauth/authorize` accept only the form session cookie (`ahem-session`).
- Health (`/q/health/*`) is not on the public port at all: it is served on the management interface, which is never published.
- Everything else is denied by default.

Keep `AHEM_HTTP_BIND=127.0.0.1` and expose only `/public/media/` and `/oauth/callback/` through your reverse proxy or tunnel, plus `/public/uploads/` when an agent outside your network [uploads media](/docs/self-hosting/public-access/#uploads). See [Public access](/docs/self-hosting/public-access/) for Cloudflare Tunnel and nginx examples.

## Second factor and step-up

The web UI at `/ui/` requires a TOTP second factor (`AHEM_SECURITY_TOTP_REQUIRED=true`, the default). The admin enrols an authenticator app at first sign-in and receives 10 single-use recovery codes.

Codes use SHA-256, so the authenticator app has to support it. An app that ignores the setting shows codes that Ahem refuses while you enrol, and the second factor is not activated: the page answers "That code did not match". Use an app that supports SHA-256, remove older Ahem entries from it and scan the current QR code again. When typing the key by hand, choose SHA-256, 6 digits and 30 seconds. The QR code is valid for 10 minutes; after that the page shows a new one, and an entry scanned from the old one no longer works. A second factor enrolled in a version that used SHA-1 stops working after the upgrade: sign in with a recovery code and replace the authenticator in `/ui/security` (which asks for another recovery code), or [reset it in the database](#reset-the-second-factor).

Replace the authenticator in `/ui/security`: it needs a fresh step-up, the current one stays active until the new one is confirmed, and confirming signs out your other sessions.

A TOTP code can be phished in real time by a fake sign-in page. A [passkey](/docs/self-hosting/passkeys/) cannot, and signing in and step-up in the web UI accept one in place of a code; with [passkey only](/docs/self-hosting/passkeys/#passkey-only) on, an account accepts no authenticator code at all; [ADR 0007](https://github.com/omatheusmesmo/ahem/blob/main/docs/adr/0007-passkeys-webauthn.md) records the decision.

Step-up is a fresh TOTP verification for sensitive actions in the web UI. A verification stays fresh for `AHEM_SECURITY_STEP_UP_MAX_AGE` (ISO-8601, default `PT15M`). When an action needs a fresh verification and there is none, the browser goes to `/ui/security/step-up` and, after a valid code or [passkey](/docs/self-hosting/passkeys/#confirm-an-action-with-a-passkey), returns to the confirmation page of that action (for a kit import, to the import form, where the import is started again; for an account connection, to the connect request itself). One verification covers every action inside the window. A user without a second factor enrolled is not asked.

The web actions that ask for step-up:

- Approve, publish now and retry of a single publication.
- Schedule and approve, which is what scheduling is for an `approver`.
- Bulk approval of publications, at any size.
- Kit import run.
- Starting an account connection.
- Disconnecting an account.

The web actions that do not ask: scheduling by an `editor`, moving on the calendar, editing, unapproving and cancelling a publication. They do not send anything outward.

REST and MCP keep their own rules. When a second factor is enrolled, the REST calls that require step-up need a valid code in the `X-Ahem-Totp` header, and they are refused while [passkey only](/docs/self-hosting/passkeys/#passkey-only) is on. The bulk approval threshold (`AHEM_SECURITY_STEP_UP_BULK_APPROVE_THRESHOLD`, default `5`) applies to REST only; the web UI asks for bulk approval at any size.

## Reset the second factor

The TOTP reset is never exposed over HTTP. If you lose both your authenticator and your recovery codes, reset it in PostgreSQL (replace `admin` with the user name) and enrol again at the next sign-in. The statement also turns [passkey only](/docs/self-hosting/passkeys/) off, which would otherwise refuse the codes of the new authenticator:

```shell
docker compose -f deploy/compose.yaml exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
update app_user set totp_enabled = false, totp_secret_enc = null, totp_secret_nonce = null, totp_key_version = null, totp_last_step = null, passkey_only = false, session_version = session_version + 1 where username = 'admin';
SQL
```

## Web sessions

Every web sign-in has a session on the server, listed under **Security** with the browser, when it was started and last seen, and the client addresses of both. The current one is marked. **Sign out** ends one session: signing out another session than the current one asks for step-up. **Sign out everywhere** ends all of them, and a plain sign-out ends the current one, so a copy of its cookie stops working too. A revoked session is refused on its next request. The last seen time is updated at most once a minute.

A session cookie that the server cannot accept (unreadable, for example after the session key changed, expired or revoked) counts as no session: the server removes it in that response. The sign-in page still opens, and any other page sends the browser there with a note that the session expired.

A second factor verification counts only from the address it was made from. When the client address of a session changes, the session stays signed in, but the next sensitive action asks for the code again, also after the old address returns. The audit log records `STEP_UP_VOIDED`. Behind a reverse proxy this needs [proxy forwarding](/docs/self-hosting/public-access/) so that Ahem sees the client address and not the proxy.

An instance administrator sees and revokes the sessions of every user with `GET /api/v1/admin/sessions` (optionally `?userId=`) and `DELETE /api/v1/admin/sessions/{id}`, or `ahem sessions list` and `ahem sessions revoke <id>`. Revoking needs the `X-Ahem-Totp` header (`--totp`) when the administrator has a second factor, and is audited as `SESSION_REVOKED`.

**Upgrading** to a release with server-side sessions signs every web user out once: cookies issued before have no session on the server and are refused.

## Configuration reference

Every variable of `deploy/.env.example` is in the [Configuration reference](/docs/configuration/), with its default. The tables below cover the most used.

All environment variables below come from `deploy/.env.example`, `deploy/compose.yaml`, `application.properties`, and the `@ConfigMapping` interfaces in `ahem-server`. Every variable is read at runtime unless noted.

### Core and security

| Variable | Default | Notes |
| --- | --- | --- |
| `POSTGRES_DB` | `ahem` | PostgreSQL database name used by Compose. |
| `POSTGRES_USER` | `ahem` | PostgreSQL user name used by Compose. |
| `POSTGRES_PASSWORD` | required | PostgreSQL password. |
| `AHEM_DB_RUNTIME_USER`, `AHEM_DB_RUNTIME_PASSWORD` | `ahem_app` in `.env.example`, password required | Compose only. The role of the running server, so `POSTGRES_USER` only migrates. Only an installation from before it may leave both unset. See [Database roles](/docs/self-hosting/database-roles/). |
| `AHEM_DB_MIGRATION_USER`, `AHEM_DB_MIGRATION_PASSWORD` | datasource user | Owner credentials for the migrations. Compose sets them when a runtime role is named. Set both or neither. |
| `AHEM_BOOTSTRAP_API_KEY` | empty | Registered as `admin` only when no API key exists yet. Must start with `ahm_`. |
| `AHEM_ADMIN_USERNAME` | `admin` | Web UI username. |
| `AHEM_ADMIN_PASSWORD_HASH` | empty | Argon2id PHC hash (`$argon2id$v=19$...`, 16-byte+ salt, 32-byte+ output), made with `ahem admin hash-password` and wrapped in single quotes in `.env`. A hash cannot be checked for length: replace a hash of a password shorter than 20 characters. |
| `AHEM_ADMIN_EMAIL` | empty | E-mail address of the administrator, stored at start while the account has none. |
| `AHEM_INVITATIONS_TTL` | `P7D` | How long an invitation link works (`PT5M` to `P30D`). |
| `AHEM_SECURITY_PASSWORD_MIN_LENGTH` | `20` | Minimum length of a new password, from 20 to 128. The server refuses to start below 20. |
| `AHEM_SESSION_ENCRYPTION_KEY` | required | Passed to `QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY` by Compose. `AHEM_SESSION_ENCRYPTION_KEY_FILE` reads it from a file. Must be at least 32 characters, or the server refuses to start. Rotating it signs everyone out. |
| `AHEM_SECURITY_LOCKOUT_MAX_ATTEMPTS` | `5` | Failures that trigger a lock or a throttle (see [Login lockout](#login-lockout)). |
| `AHEM_SECURITY_LOCKOUT_DURATION` | `PT15M` | ISO-8601 length of a lock or a throttle. An expired one starts a new window. |
| `AHEM_SECURITY_LOCKOUT_BASE_DELAY` | `PT0S` | Pause after every failed sign-in or step-up, the same for every kind of failure, capped at 5 seconds. |
| `AHEM_VAULT_KEYS_1`, `_2`, `_3` | empty | 32-byte base64 AES-256-GCM keys by version. Never reuse a version number. |
| `AHEM_VAULT_ACTIVE_KEY_VERSION` | `1` | Vault key version used for new writes. |
| `AHEM_PUBLIC_BASE_URL` | `http://localhost:8080` | Address you open Ahem at, for `{AHEM_PUBLIC_BASE_URL}/oauth/callback/{network}` and invitation links. |
| `AHEM_PUBLIC_MEDIA_BASE_URL` | `AHEM_PUBLIC_BASE_URL` | Public `https` origin of `/public/media/...`, for Instagram. |
| `AHEM_PUBLIC_MEDIA_SIGNING_KEY` | required | HMAC-SHA256 key signing temporary public media URLs. |
| `AHEM_REQUEST_MAX_BODY_SIZE` | `1M` | Largest request body on every route except `POST /api/v1/media`. Larger bodies, and chunked bodies without a `Content-Length`, get `413 Payload Too Large`. |
| `AHEM_PUBLIC_MEDIA_TTL` | `PT15M` | ISO-8601 lifetime for signed public media URLs. Reel video and cover links use 25 hours while publishing. |
| `AHEM_IMAGE` | `ghcr.io/omatheusmesmo/ahem:0.1.0` | Container image in Compose. |
| `AHEM_HTTP_BIND` | `127.0.0.1` | Host interface binding in Compose. |
| `AHEM_HTTP_PORT` | `8080` | Host port mapping in Compose. |
| `AHEM_EGRESS_SUBNET` | `172.30.251.0/28` | Subnet of the Compose network with a way out. The [firewall rules](/docs/self-hosting/network-isolation/#block-the-home-network) name it. |
| `AHEM_MAX_HEAP` | `256m` | Native heap limit passed as `-Xmx${AHEM_MAX_HEAP}`. |
| `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED` | `true` | Allows public `POST /oauth/register`. When `false` the endpoint returns an OAuth error and the metadata document omits `registration_endpoint`. |

### OAuth authorization server

The built-in OAuth 2.1 authorization server at `/oauth/authorize` issues tokens for the CLI and other clients you register at `/oauth/register`. Its consent page never preselects `approver`: the default is the lowest requested role, capped at `editor`. When TOTP is enrolled, authorizing `approver` requires a fresh web step-up at `/ui/security/step-up`. Without one, the page grants nothing and offers no role to pick: choose **Verify with your authenticator and continue**, which returns to the same authorization request, then select `approver` and choose **Authorize**. **Choose another role** shows the role choices again, and **Deny** refuses the client. The step-up window is 15 minutes (`ahem.security.step-up.max-age`, default `PT15M`). The check reads TOTP enrolment from the database, so a stale or missing web session never grants `approver`. An account without TOTP enrolled needs no second factor for an `approver` grant, so keep `AHEM_SECURITY_TOTP_REQUIRED=true` (the default) unless you accept that. The page also names the host that will receive the authorization code when the redirect URI is not a loopback address, so an unexpected client host is visible before you approve. Set `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED=false` on an instance that only uses API keys. The consent page names the redirect host when it is not a loopback address.

A client with no browser of its own, such as the CLI on a remote server, can sign in from another device (RFC 8628): it asks `/oauth/device_authorization` for a short code, and you type that code at `/ui/device` on any device where you can sign in. The same rules for roles and for `approver` apply. See [Sign in from another device](/docs/cli/#sign-in-from-another-device).

#### Upgrade note: approver grants issued before this change

Approver grants issued before this change stay valid until their refresh tokens expire (30 days by default). Nothing revokes them automatically. To revoke them, sign in to the web UI, open `/ui/access` and click revoke on each OAuth grant whose role is `approver`. Grants with the `reader` or `editor` role are not affected.

### Retention and cleanup

Several tables grow from requests that need no authentication: failed sign-ins and refused requests add audit events, and every `POST /oauth/register` adds an OAuth client. A background job removes what has outlived its retention, in batches of `AHEM_RETENTION_BATCH_SIZE` rows, one transaction each. A run deletes at most 20 batches of each kind and leaves the rest to the next run.

| Variable | Default | Minimum | What is removed |
| --- | --- | --- | --- |
| `AHEM_RETENTION_INTERVAL` | `PT1H` | `PT1M` | How often the job runs. |
| `AHEM_RETENTION_BATCH_SIZE` | `500` | `1` (maximum `5000`) | Rows deleted per transaction. |
| `AHEM_RETENTION_AUDIT_EVENTS` | `P180D` | `P30D` | Audit events older than this. |
| `AHEM_RETENTION_UNUSED_CLIENT_AGE` | `PT24H` | `PT1H` | OAuth clients registered this long ago that have no grant and no live authorization code. |
| `AHEM_RETENTION_MAX_UNUSED_CLIENTS` | `500` | `1` | Not a removal: registration is refused while this many clients have no grant. |
| `AHEM_RETENTION_EXPIRED_GRACE` | `P1D` | `PT1H` | Authorization codes, access and refresh tokens, device sign-ins, pending account connections and web sessions, this long after they expire (web sessions also after they are revoked). |
| `AHEM_RETENTION_REVOKED_GRANTS` | `P30D` | `P1D` | Revoked grants and their tokens, this long after the revocation. Also grants with no token left that were last used this long ago. |
| `AHEM_RETENTION_INVITATIONS` | `P30D` | `P1D` | Invitations, this long after they expired, whether used, revoked or not. |
| `AHEM_RETENTION_MEDIA_PUBLISHED` | `P7D` | `PT1H` (`0` turns it off) | Media files whose publications all ended (published or cancelled) this long ago. |
| `AHEM_RETENTION_MEDIA_UNUSED` | `P30D` | `PT1H` (`0` turns it off) | Media files that no publication or composition ever used, this long after their last upload. |

An active grant is never removed, and neither is its client or any token of it that has not expired. A client whose grants have all been removed is removed too, so a tool that stored its `client_id` has to register again.

Every batch that removes something writes a `RETENTION_PURGE` audit event, in the same transaction, naming what was removed, how many rows and the cutoff. Deleted rows cannot be recovered. If you must keep the audit log for longer, raise `AHEM_RETENTION_AUDIT_EVENTS` or export it with `GET /api/v1/admin/audit`.

When registration is refused with `temporarily_unavailable` and the description names `ahem.retention.max-unused-clients`, something registers clients without completing the authorization. Wait for the cleanup, raise the limit, or set `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED=false`.

#### Media cleanup

Ahem publishes content, it is not a media library, so the files leave the disk once they are no longer needed. The cleanup is **on by default**, also after an upgrade: the first run logs how many files and bytes it removes. To keep every file, set both variables to `0` before you upgrade.

A file stays as long as a publication in draft, scheduled, approved, publishing, failed or needs-attention state uses it, or a composition holds it and has not been published since its last change. The row of a removed file stays with its hash, name and size, so the history of a publication still says what was sent, and the web UI shows "File removed after publishing". Removed bytes no longer count for the per user limit. To use the content again, upload the same file again.

A bare number is read as seconds: write `P7D`, not `7`.

### Audit log lines and security alerts

[Security alerts and audit log](/docs/self-hosting/security-alerts/) describes the log line, the alerts and the `AHEM_NOTIFY_*` variables.

### Login lockout

Password failures of a user with TOTP are throttled per username and client address. After `AHEM_SECURITY_LOCKOUT_MAX_ATTEMPTS` failures from one address, that address is refused for that username for `AHEM_SECURITY_LOCKOUT_DURATION`. The correct password from another address still reaches the second factor, so an anonymous client cannot hold the owner's login closed. Second-factor failures (the login code or passkey, and web step-up) and password failures of a user without TOTP lock the account for `AHEM_SECURITY_LOCKOUT_DURATION`. REST step-up failures (`X-Ahem-Totp`) are counted per API key or OAuth grant and refuse only that credential, so a locked web login never blocks an API key. Responses never reveal whether a username exists or is throttled, and every failed sign-in pauses for the same `AHEM_SECURITY_LOCKOUT_BASE_DELAY`. A recovery code that cannot be checked because the server is busy hashing counts as a failure too: try again, and note that the attempt counts towards the lock.

The client address is the connection peer. When a trusted reverse proxy or tunnel is configured for proxy forwarding, it is the address that proxy appends to `X-Forwarded-For`, never a value the client supplied. Read [Public access](/docs/self-hosting/public-access/) before you enable forwarding. Throttle state is kept in memory, is bounded, and resets when the server restarts.

**Trade-offs.** The per-address throttle does not bound guessing spread over many addresses, such as a botnet or a range of IPv6 addresses. Ahem deliberately has no per-username ceiling: an anonymous client could trip it from anywhere, and that is the lockout denial of service this section removes. The defences against it are the 20-character minimum for new passwords and the [alert on repeated failures](/docs/self-hosting/security-alerts/). Use a long, unique password and enrol the second factor.

**Accounts without TOTP.** An account that has not enrolled TOTP, or runs with `AHEM_SECURITY_TOTP_REQUIRED=false`, has only its password. Anonymous password failures can lock it again and again for `AHEM_SECURITY_LOCKOUT_DURATION`, and the owner cannot avoid that lock until the second factor is enrolled. Enrol TOTP before the server is reachable from outside your LAN.

### Media and kits

| Variable | Default | Notes |
| --- | --- | --- |
| `AHEM_MEDIA_ROOT` | `/data/media` | Content-addressed media root directory, one subdirectory per user. |
| `AHEM_MEDIA_UPLOADS_DIR` | `/data/media/.uploads` | Temporary multipart and upload staging directory. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | `#RRGGBB` fill color used when flattening transparent PNGs to JPEG for Instagram. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG quality (0 to 1) for Instagram variants. |
| `AHEM_MEDIA_MIN_FREE_SPACE` | `5G` | Free space kept on the media volume. An upload, kit import or generated variant that would leave less gets `507 Insufficient Storage`. An upload of known size needs room for twice its size while the temporary file and the stored copy exist. Publishing stored media keeps working and readiness does not fail. `0` turns it off. The instance administrator sees total, free and media bytes on the Storage page and at `GET /api/v1/admin/storage`, and gets the `STORAGE_LOW` [security alert](/docs/self-hosting/security-alerts/) below twice this value. |
| `AHEM_KITS_ROOT` | `/data/kits` | Root directory for local kit imports, which only the instance administrator can run. |

### Publishing engine, caps, and calendar

| Variable | Default | Notes |
| --- | --- | --- |
| `AHEM_APPROVAL_REQUIRED` | `true` | Requires `APPROVED` status before publishing. LinkedIn and Instagram always enforce approval even if set to `false`. |
| `AHEM_SCHEDULER_POLL_INTERVAL` | `5s` | How often the scheduler claims due publications. |
| `AHEM_SCHEDULER_PER_OWNER_BATCH_SIZE` | `4` | How many publications of one user a single tick claims. Users take turns, so a backlog of one does not hold up another. |
| `AHEM_PUBLISHING_GRACE_PERIOD` | `PT2M` | [Cancel window](#cancel-window) before a publication that would go out at once. `0` disables it. |
| `AHEM_PUBLISHING_DAILY_CAP_PER_ACCOUNT` | `10` | Fallback per-account daily cap. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X` | `30` | Conservative daily cap per X account. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_LINKEDIN` | `5` | Conservative daily cap per LinkedIn account. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Conservative daily cap per Instagram account. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE` | `5` | Conservative daily cap per YouTube channel. |
| `AHEM_CALENDAR_MIN_LEAD_TIME` | `5m` | Minimum lead time before a scheduled slot. |
| `AHEM_CALENDAR_RULES_MAX_PER_NETWORK_PER_DAY` | `ERROR` | Severity for max-per-network-per-day calendar rule. |
| `AHEM_CALENDAR_RULES_QUIET_WEEKDAY` | `ERROR` | Severity for the [quiet weekday](/docs/calendar-rules/) calendar rule. |

The server reports the values it enforces, with this configuration applied: `GET /api/v1/rules` (role `reader`), `ahem rules`, and the MCP resource `ahem://rules/calendar`. The response holds the calendar policy and, per network and format, the daily cap and the text and media limits.

#### Cancel window

Publish now, a retry, and an approval given after the scheduled time or less than the grace period before it do not publish at once. The publication waits for `AHEM_PUBLISHING_GRACE_PERIOD` (2 minutes by default), counted from that action, so that you can still stop it: cancel or unapprove it in the web UI, with `ahem pub cancel` or `ahem pub unapprove`, or with the REST API. The publication page shows the time left. A publication approved at least one grace period ahead of its scheduled time is not delayed. Keep the grace period below `AHEM_CALENDAR_MIN_LEAD_TIME`, or ordinary approvals close to the slot go out after their scheduled time. With `AHEM_APPROVAL_REQUIRED=false`, an X or YouTube publication that is due or inside its window cannot be unapproved, because it would then be sent without approval: cancel it instead.

### Network credentials and options

Per-network variables are documented in detail in the individual network guides under [Networks](/docs/networks/). Compose passes all of them to the server when you set them in `deploy/.env`.

| Variable | Default | Network |
| --- | --- | --- |
| `AHEM_NETWORKS_X_ENABLED`, `_CLIENT_ID`, `_CLIENT_SECRET` | `false`, empty | [X](/docs/networks/x/) |
| `AHEM_NETWORKS_X_PRICE_POST` | `0.015` | [X](/docs/networks/x/) |
| `AHEM_NETWORKS_X_PRICE_POST_WITH_URL` | `0.20` | [X](/docs/networks/x/) |
| `AHEM_NETWORKS_X_PRICE_POST_READ` | `0.001` | [X](/docs/networks/x/) |
| `AHEM_NETWORKS_X_MONTHLY_BUDGET` | unset | [X](/docs/networks/x/) |
| `AHEM_NETWORKS_LINKEDIN_ENABLED`, `_CLIENT_ID`, `_CLIENT_SECRET` | `false`, empty | [LinkedIn](/docs/networks/linkedin/) |
| `AHEM_NETWORKS_LINKEDIN_API_VERSION` | `202611` | [LinkedIn](/docs/networks/linkedin/) |
| `AHEM_NETWORKS_LINKEDIN_SCOPES` | `openid profile w_member_social` | [LinkedIn](/docs/networks/linkedin/) |
| `AHEM_NETWORKS_INSTAGRAM_ENABLED`, `_CLIENT_ID`, `_CLIENT_SECRET` | `false`, empty | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_CONFIGURATION_ID` | empty | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic,instagram_business_content_publish,instagram_business_manage_insights` | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | [Instagram](/docs/networks/instagram/) |
| `AHEM_NETWORKS_YOUTUBE_ENABLED`, `_CLIENT_ID`, `_CLIENT_SECRET` | `false`, empty | [YouTube](/docs/networks/youtube/) |

## Health checks

Health is served on the management interface only (port `9000`, see [Step 3](#step-3-start-the-stack)):

- `/q/health/ready` checks PostgreSQL, that `AHEM_MEDIA_ROOT` is writable, the active vault key, the time zone data and the public media gateway.
- `/q/health/live` checks that the scheduler is still polling.
- `/q/health/group/accounts` lists accounts that need to be authorized again or are close to expiry, and `/q/health/group/networks` shows the circuit breaker of each network. Neither fails readiness.

Ahem has no Micrometer or Prometheus metrics, to stay within the memory budget of a small board. For logs and traces, see [Logs and troubleshooting](/docs/self-hosting/logging/).

## Token refresh failures

Ahem renews the access tokens of X, YouTube, Instagram and LinkedIn (when LinkedIn issued a refresh token) on its own. An account is marked `NEEDS_REAUTH`, and has to be connected again, only when the network answers that the grant is no longer valid:

| Network | Answer that marks the account |
| --- | --- |
| X | HTTP 400 or 401 with `invalid_grant`, or `invalid_request` saying the token was invalid |
| LinkedIn | HTTP 400 or 401 with `invalid_grant`, or `invalid_request` saying the grant is invalid, expired or revoked |
| YouTube | HTTP 400 or 401 with `invalid_grant` |
| Instagram | HTTP 400 or 401 with Graph error code `190` |

A timeout, a connection failure, a 5xx, a 429 or any other answer (a wrong client secret, for example) leaves the account connected and the stored tokens untouched. The delay before the next attempt starts at `AHEM_SCHEDULER_BASE_BACKOFF` (`5s`), doubles up to `AHEM_SCHEDULER_MAX_BACKOFF` (`10m`), and is longer when the network asks for it through `Retry-After` or its rate limit headers. The scheduled refresh runs every `AHEM_OAUTH_REFRESH_EVERY` (`5m`), so in practice that is the shortest interval between scheduled attempts.

After `AHEM_SCHEDULER_MAX_ATTEMPTS` (`5`) failures in a row the account health reads `REFRESH_FAILING` (accounts page, `GET /api/v1/accounts/health`, `ahem accounts health`), and Ahem keeps trying at the delays above until the refresh succeeds, the network refuses the grant or the refresh token expires. The count is kept in memory by each server instance, so a restart starts it again.

## Backups and restore

Back up three things together:

1. **PostgreSQL database**: contains publications, accounts, encrypted OAuth credentials, and API key hashes.
2. **`ahem-data` volume (`/data`)**: contains uploaded media assets and cached JPEG variants.
3. **Secrets**: store `deploy/.env` (especially `AHEM_VAULT_KEYS_*`) in an external password manager or encrypted backup. A database dump without the active vault key cannot decrypt stored tokens.

### Backup

```shell
# Dump PostgreSQL
docker compose -f deploy/compose.yaml exec -T postgres \
  sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' \
  > ahem-db-$(date +%Y%m%d).dump

# Archive the media volume
docker run --rm -v ahem_ahem-data:/data:ro -v "$(pwd)":/backup alpine \
  tar czf /backup/ahem-data-$(date +%Y%m%d).tar.gz -C /data .
```

A backup job that only adds files keeps every removed media file forever, and the backup storage fills up. To mirror the removals with a grace period, back up into a new dated snapshot and delete old snapshots (restic `forget --prune`, borg `prune`), or keep removed files aside for some days, for example with `rclone sync /data/media remote:ahem/media --backup-dir remote:ahem/removed/$(date +%Y%m%d)` and a rule that expires `removed/` after your grace period. Dump the database in the same run, so that rows and files match.

### Restore

Stop the `ahem` service, restore both artifacts, then start it again with the matching vault keys in `deploy/.env`:

```shell
docker compose -f deploy/compose.yaml stop ahem

docker compose -f deploy/compose.yaml exec -T postgres \
  sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists' \
  < ahem-db-YYYYMMDD.dump

docker run --rm -v ahem_ahem-data:/data -v "$(pwd)":/backup alpine \
  sh -c 'rm -rf /data/* && tar xzf /backup/ahem-data-YYYYMMDD.tar.gz -C /data'

docker compose -f deploy/compose.yaml start ahem
```

## Vault key rotation

Never reuse a vault key version number, and never remove an old key before rotating every stored row. `deploy/compose.yaml` passes versions `1`, `2`, and `3` out of the box.

1. Generate a new 32-byte base64 key:

   ```shell
   openssl rand -base64 32
   ```

2. Add it to `deploy/.env` as `AHEM_VAULT_KEYS_2` (leaving `AHEM_VAULT_KEYS_1` intact) and set:

   ```dotenv
   AHEM_VAULT_ACTIVE_KEY_VERSION=2
   ```

3. Restart Ahem so it loads both keys:

   ```shell
   docker compose -f deploy/compose.yaml up -d ahem
   ```

4. Re-encrypt all stored credentials with an `admin` API key:

   ```shell
   curl -X POST -H "Authorization: Bearer $ADMIN_KEY" \
     http://127.0.0.1:8080/api/v1/admin/vault/rotate
   ```

   The response returns `activeKeyVersion` and the count of re-encrypted rows (`reencrypted`). Calling the endpoint again is safe and changes nothing.

5. Only after rotation succeeds and you have backed up the new key, remove `AHEM_VAULT_KEYS_1` from `deploy/.env` and restart.

## Get the ahem CLI

The `ahem` CLI is a single native executable for `linux/amd64` and `linux/arm64`. It runs on the server host or on any other machine.

| Build | Where | Archive |
| --- | --- | --- |
| Release | The GitHub Release of a `v<version>` tag | `ahem-cli-<version>-linux-<arch>.tar.gz` |
| Development | The rolling [`dev` pre-release](https://github.com/omatheusmesmo/ahem/releases/tag/dev), replaced on every push to `main` | `ahem-cli-dev-<commit>-linux-<arch>.tar.gz` |

Both downloads need no GitHub account. Each archive has a `.sha256` file next to it. To download the release and check it, in an empty directory:

```shell
version=0.1.0
arch=arm64
url=https://github.com/omatheusmesmo/ahem/releases/download/v$version/ahem-cli-$version-linux-$arch.tar.gz
curl -fsSLO "$url"
curl -fsSLO "$url.sha256"
sha256sum -c ahem-cli-"$version"-linux-"$arch".tar.gz.sha256
tar -xzf ahem-cli-"$version"-linux-"$arch".tar.gz ahem
./ahem version --verbose
```

Use `arch=amd64` on an x86 host. The checksum shows that the download is complete. To check that the archive was built by this repository, verify its provenance with the GitHub CLI:

```shell
gh attestation verify ahem-cli-"$version"-linux-"$arch".tar.gz --repo omatheusmesmo/ahem
```

The development build has the commit in its file name, so look its files up first, in another empty directory:

```shell
arch=arm64
curl -fsSL https://api.github.com/repos/omatheusmesmo/ahem/releases/tags/dev \
  | jq -r --arg arch "linux-$arch" '.assets[].browser_download_url | select(contains($arch))' \
  | xargs -n1 curl -fsSLO
sha256sum -c ahem-cli-dev-*-linux-"$arch".tar.gz.sha256
tar -xzf ahem-cli-dev-*-linux-"$arch".tar.gz ahem
./ahem version --verbose
```

`version --verbose` prints the commit the build was made from. Verify its provenance in the same way:

```shell
gh attestation verify ahem-cli-dev-*-linux-"$arch".tar.gz --repo omatheusmesmo/ahem
```

The installer script of the repository does the download and the checksum in one step: `bash deploy/install-cli.sh 0.1.0` for the release, or `bash deploy/install-cli.sh dev` for the development build.

## Run the MCP server

`ahem-mcp` is a separate process that gives agents the Ahem tools over Streamable HTTP on `/mcp`. It holds no key: each MCP client sends its own OAuth access token or API key, and the server forwards it to Ahem.

### With Docker Compose

The Compose file has an `ahem-mcp` service that starts only with the `mcp` profile. It calls Ahem at `http://ahem:8080` (`AHEM_MCP_API_URL`) and announces `AHEM_PUBLIC_BASE_URL` to OAuth clients (`AHEM_MCP_SERVER_URL`), joins only the outbound network (never the database network), and is limited to 128 MB of memory (`-Xmx64m`, `AHEM_MCP_MAX_HEAP`).

The base file publishes no port for it. Add `deploy/compose.mcp-port.yaml` to publish it on the loopback address of the host, port `AHEM_MCP_PORT` (default `8081`):

```shell
docker compose -f deploy/compose.yaml -f deploy/compose.mcp-port.yaml --profile mcp up -d
claude mcp add --transport http ahem http://127.0.0.1:8081/mcp
```

Then run `/mcp` in a session, choose `ahem` and authenticate: the browser opens the Ahem consent page. For a client without OAuth, or an agent that runs unattended, use an `editor` key instead:

```shell
claude mcp add --transport http ahem http://127.0.0.1:8081/mcp --header "Authorization: Bearer ahm_..."
```

Pass the same files and `--profile mcp` to later `docker compose` commands, or the MCP server is left out of them.

From another machine, use an SSH tunnel (`ssh -L 8081:127.0.0.1:8081 user@host`) and the same URL. To serve it through a reverse proxy on the host instead, terminate TLS there and set `AHEM_MCP_PUBLIC_BASE_URL` to the public origin, for example `https://ahem.example.com`. Do not publish `/mcp` on the internet without reading [Public access](/docs/self-hosting/public-access/).

For OAuth, the client and your browser must be able to open the sign-in endpoints of the server at `AHEM_PUBLIC_BASE_URL`. The default, `http://localhost:8080`, works only for a client on the host itself, or through a tunnel of that port too. A [public access](/docs/self-hosting/public-access/) setup that exposes only the media gateway and the OAuth callback does not expose those endpoints. The two addresses are explained in [MCP](/docs/mcp/#the-two-addresses). Ahem sees every MCP client at the address of the MCP container, so they share one budget of refused requests (`AHEM_SECURITY_RATE_LIMIT_API_401_PER_MINUTE`).

### The image

`ghcr.io/omatheusmesmo/ahem-mcp` is published for `linux/amd64` and `linux/arm64`: the version tags on a release, and `dev` on every push to `main`. Pull it by digest and pin that digest in `deploy/.env`:

```shell
digest=$(docker buildx imagetools inspect ghcr.io/omatheusmesmo/ahem-mcp:0.1.0 --format '{{.Manifest.Digest}}')
docker pull "ghcr.io/omatheusmesmo/ahem-mcp@$digest"
echo "AHEM_MCP_IMAGE=ghcr.io/omatheusmesmo/ahem-mcp@$digest"
```

It is signed and attested like the server image. Verify it with the steps of [Verify the image before you run it](#verify-the-image-before-you-run-it), with `ahem-mcp` as the image name and `publish-mcp-image.yml` in place of `publish-images.yml` in the certificate identity.

### The binary

Releases also carry `ahem-mcp-<version>-linux-<arch>.tar.gz` with its `.sha256` file. Check it with `sha256sum -c` and `gh attestation verify`, as for the CLI. Outside a container, bind it to loopback:

```shell
QUARKUS_HTTP_HOST=127.0.0.1 AHEM_MCP_SERVER_URL=http://localhost:8080 ./ahem-mcp
```

When the binary reaches Ahem at another address than clients do, set `AHEM_MCP_SERVER_URL` to the public one and `AHEM_MCP_API_URL` to the other.

## Verify the image before you run it

Every image that the publish workflow pushes to `ghcr.io/omatheusmesmo/ahem` is signed and carries attestations that you can check before you run it:

- a keyless [cosign](https://docs.sigstore.dev/cosign/installation/) signature made by the publish workflow of this repository. Sigstore also records it in its public transparency log. Use cosign 3 or later: the signature is stored in the bundle format that an older cosign does not read, and it answers `no signatures found`;
- a GitHub build provenance attestation, which records the repository, the commit and the workflow run that built the image;
- a CycloneDX SBOM attestation for each platform image (`linux/amd64` and `linux/arm64`);
- a CycloneDX SBOM attestation of the Maven dependencies of the build, made from the same commit and attached to the index digest.

The digest that matters is the **index digest** (also called the manifest digest). It identifies the multi-platform image, and `docker pull` resolves it to the image for your platform. Pin the index digest in `deploy/.env`. The platform digests are only needed to read the SBOM of one platform.

Commands below work for a release tag such as `0.1.0` and for the `dev` tag (built from `main`). Replace `<tag>` with the tag you check.

### Step 1: find the index digest

```shell
docker buildx imagetools inspect ghcr.io/omatheusmesmo/ahem:<tag> --format '{{.Manifest.Digest}}'
```

The result starts with `sha256:`. Use it as `<digest>` in the following steps, so that each check covers exactly the image you will run and not whatever the tag points to later.

### Step 2: verify the cosign signature

The identity is the workflow run that built the image. It is `refs/tags/v<version>` for a release, for example `refs/tags/v0.1.0` as below, and `refs/heads/main` for `dev`. The issuer is the GitHub Actions OIDC issuer for every image. The publishing workflows push `dev` only from a commit of `main` and a version only from its release commit, so do not accept an identity that names another branch.

```shell
cosign verify \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  --certificate-identity https://github.com/omatheusmesmo/ahem/.github/workflows/publish-images.yml@refs/tags/v0.1.0 \
  ghcr.io/omatheusmesmo/ahem@<digest>
```

A failed check means that no signature matches the identity and the digest, so do not run the image. A passing check prints the signed claims as JSON.

### Step 3: verify the build provenance

```shell
gh attestation verify oci://ghcr.io/omatheusmesmo/ahem@<digest> --repo omatheusmesmo/ahem
```

The command fails when the attestation is missing or does not match the repository.

### Step 4: read the SBOM of the Maven dependencies

The Maven SBOM lists the Java libraries the server was built with. It is attached to the index digest:

```shell
gh attestation verify oci://ghcr.io/omatheusmesmo/ahem@<digest> --repo omatheusmesmo/ahem \
  --predicate-type https://cyclonedx.org/bom --format json \
  | jq '.[0].verificationResult.statement.predicate' > ahem-maven.cdx.json
```

The file also records the libraries used only while building, marked with the CycloneDX scope `excluded`. List the components that ship in the server with `jq -r '.components[] | select(.scope != "excluded") | "\(.name) \(.version)"' ahem-maven.cdx.json`. Check that list against new advisories with any scanner that reads CycloneDX JSON, for example `trivy sbom ahem-maven.cdx.json`.

### Step 5: read the SBOM of one platform image

Find the digest of your platform (`linux/arm64` on the Orange Pi 5, `linux/amd64` on an x86 host):

```shell
docker buildx imagetools inspect ghcr.io/omatheusmesmo/ahem@<digest> \
  --format '{{range .Manifest.Manifests}}{{.Platform.OS}}/{{.Platform.Architecture}} {{.Digest}}{{"\n"}}{{end}}'
```

Then verify the signature and the SBOM of that platform digest with the commands of steps 2 and 4, using `<platform-digest>` in place of `<digest>` and `--predicate-type https://cyclonedx.org/bom`, and save the result as `ahem-image.cdx.json`.

The image SBOM describes what is in the container: the base image packages and the native executable. Ahem's Java libraries are compiled into the native executable, so the image SBOM lists little of them. Use the Maven SBOM from step 4 for the Java dependencies, and the image SBOM for the base image and the executable.

### Step 6: pin the index digest and start the stack

After the checks pass, set the digest form in `deploy/.env`:

```dotenv
AHEM_IMAGE=ghcr.io/omatheusmesmo/ahem@sha256:<digest>
```

Then pull and start the server again:

```shell
docker compose -f deploy/compose.yaml pull ahem
docker compose -f deploy/compose.yaml up -d ahem
```

This repository's Renovate configuration does not update `deploy/.env`, so move the digest yourself after you check each new release. Repeat steps 1 to 6 each time you upgrade.

## Upgrades

1. Back up PostgreSQL and check that your vault keys are backed up off-machine.
2. Pull or load the new image tag and update `AHEM_IMAGE` in `deploy/.env` (or rebuild from the updated checkout).
3. Recreate only the server container:

   ```shell
   docker compose -f deploy/compose.yaml up -d ahem
   ```

   With a `compose.yaml` of this release, `database-role` runs first. An installation with one database role keeps working and can [switch to two](/docs/self-hosting/database-roles/#existing-installation).

4. Watch startup logs and confirm readiness:

   ```shell
   docker compose -f deploy/compose.yaml logs -f ahem
   docker compose -f deploy/compose.yaml exec ahem /work/healthcheck && echo ready
   ```

Flyway applies new database migrations automatically on startup, and Hibernate validates the schema before serving requests. Keep `AHEM_VAULT_KEYS_*` and `AHEM_PUBLIC_MEDIA_SIGNING_KEY` unchanged across normal upgrades.

The migrations `V1` to `V20` of early development builds were squashed into a single `V1__initial_schema.sql`. A database created with that old chain cannot be upgraded in place: start on a fresh database. Since then, every schema change is a new migration.
