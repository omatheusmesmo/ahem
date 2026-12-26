---
title: Configuration reference
description: Every environment variable of deploy/.env.example, with its default.
---

Settings are environment variables. With Compose you write them in `deploy/.env`, which starts as a copy of
`deploy/.env.example`, and then run `docker compose -f deploy/compose.yaml up -d` again.

## TL;DR

- This page lists the environment variables of `deploy/.env.example`, with their defaults, for whoever runs the server.
- To set up a new server, start with [Self-hosting](/docs/self-hosting/), then look up a variable here.
- With Compose, edit `deploy/.env` and run `docker compose -f deploy/compose.yaml up -d` again.

`deploy/compose.yaml` passes each variable to the container that reads it, and a variable you do not set
keeps its default. The blank lines that the example file already has are fine. Do not uncomment another setting
and leave it blank: for some settings an empty value stops the server from starting.

The exceptions are the variables that the `ahem` CLI and an `ahem-mcp` binary run outside Compose read from
their own environment. Their sections say so.

In the Default column, **required** means the stack does not work without a value, and **empty** means the
feature is off or nothing is set.

## Database

See [Database roles](/docs/self-hosting/database-roles/) for the two role setup. Compose reads these and builds the connection from them.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `POSTGRES_PASSWORD` | required | Password of the database owner. | Set once, before the first start. |
| `POSTGRES_PASSWORD_FILE` | empty | File with that password, instead of the value. | With Docker secrets. |
| `POSTGRES_DB` | `ahem` | Database name. | Rarely. |
| `POSTGRES_USER` | `ahem` | Database owner. | Rarely. |
| `AHEM_DB_RUNTIME_USER` | `ahem_app` in `.env.example` | Role of the running server, with fewer rights than the owner. | Set before the first start. |
| `AHEM_DB_RUNTIME_PASSWORD` | required for a new installation | Password of the runtime role. | Before the first start, and to change it. |
| `AHEM_DB_RUNTIME_PASSWORD_FILE` | empty | File with that password. | With Docker secrets. |
| `AHEM_DB_MIGRATION_PASSWORD_FILE` | empty | File with the password of the role that runs migrations. | With Docker secrets and two roles. |

## First sign-in and accounts

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_BOOTSTRAP_API_KEY` | empty | First API key, with the admin role, registered while there is no key yet. | Set for the first start, then revoke it and remove it. |
| `AHEM_ADMIN_USERNAME` | `admin` | Web UI administrator, stored at the first start. | Before the first start. |
| `AHEM_ADMIN_PASSWORD_HASH` | empty | Argon2id hash of the administrator password. Nobody can sign in while it is empty. | Before the first start. Keep the single quotes. |
| `AHEM_ADMIN_EMAIL` | empty | E-mail of the administrator, stored while the account has none. | When you use an identity-aware proxy. |
| `AHEM_INVITATIONS_TTL` | `P7D` | How long an invitation link works (PT5M to P30D). | To give people more or less time. |
| `AHEM_SESSION_ENCRYPTION_KEY` | required | Encrypts the web session cookie. At least 32 characters. | Changing it signs everyone out. |
| `AHEM_USERS_DELETION_RETRY_EVERY` | `1m` | How often an unfinished user deletion is tried again. See [Users and invitations](/docs/self-hosting/users/). | Rarely. |
| `AHEM_USERS_DELETION_REVOCATION_DEADLINE` | `24h` | How long a deletion waits for an unavailable vault before it removes a token without revoking it at the network. | Rarely. |
| `AHEM_SESSION_ENCRYPTION_KEY_FILE` | empty | File with that key. | With Docker secrets. |

## Sign-in security

Durations are ISO-8601, for example PT15M is 15 minutes and P7D is 7 days.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_SECURITY_PASSWORD_MIN_LENGTH` | `20` | Shortest password accepted. | To require longer passwords. |
| `AHEM_SECURITY_TOTP_REQUIRED` | `true` | Users must use an authenticator app. | Keep it on. |
| `AHEM_SECURITY_TOTP_ISSUER` | `Ahem` | Name shown in the authenticator app. | To tell instances apart. |
| `AHEM_SECURITY_PASSKEYS_ORIGIN` | empty | Address where the browser opens the web UI, for [passkeys](/docs/self-hosting/passkeys/). Empty leaves them off. | Once you want passkeys. |
| `AHEM_SECURITY_LOCKOUT_MAX_ATTEMPTS` | `5` | Failures before a lock or throttle. | Rarely. |
| `AHEM_SECURITY_LOCKOUT_DURATION` | `PT15M` | How long it lasts. | Rarely. |
| `AHEM_SECURITY_LOCKOUT_BASE_DELAY` | `PT0S` | Pause added after a failure. | To slow down guessing further. |
| `AHEM_SECURITY_SESSION_IDLE_TIMEOUT` | `PT30M` | Web session ends after this long without use. | To sign out sooner or later. |
| `AHEM_SECURITY_SESSION_ABSOLUTE_TIMEOUT` | `PT12H` | Web session ends after this long in any case. | To sign out sooner or later. |
| `AHEM_SECURITY_STEP_UP_MAX_AGE` | `PT15M` | How long a second factor check counts for approve, publish now and retry. | To be asked more or less often. |
| `AHEM_SECURITY_STEP_UP_BULK_APPROVE_THRESHOLD` | `5` | The REST bulk approve asks for a code above this many ids, and always for a series. | Rarely. |
| `AHEM_SECURITY_API_KEY_STALE_WARNING_DAYS` | `90` | Keys unused for this many days are flagged on the Access page. | To review keys sooner. |
| `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED` | `true` | Lets OAuth clients register themselves. | Set false when you only use API keys. |
| `AHEM_OAUTH_SERVER_DEVICE_CODE_TTL` | `PT10M` | How long a code of a [sign-in from another device](/docs/cli/#sign-in-from-another-device) works. | Rarely. |
| `AHEM_OAUTH_SERVER_DEVICE_POLL_INTERVAL` | `PT10S` | How often a waiting device may ask for its token. | Lower it only if you also raise the token endpoint rate limit. |
| `AHEM_OAUTH_SERVER_MAX_DEVICE_AUTHORIZATIONS` | `500` | Most device sign-ins waiting at once, whole instance. | Rarely. |
| `AHEM_OAUTH_SERVER_MAX_DEVICE_AUTHORIZATIONS_PER_CLIENT` | `5` | Most device sign-ins waiting at once for one client. | Rarely. |

## Rate limits

Raise a limit only when a normal use of yours hits it. The surfaces are described in [Public access](/docs/self-hosting/public-access/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE` | `5` | Sign-in attempts. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_LOGIN_INSTANCE_PER_MINUTE` | `50` | Sign-in attempts, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_UI_ANONYMOUS_PER_MINUTE` | `30` | Web pages without a session. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_TOKEN_PER_MINUTE` | `10` | OAuth token requests. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_TOKEN_INSTANCE_PER_MINUTE` | `100` | OAuth token requests, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_DEVICE_PER_MINUTE` | `5` | Device sign-in requests. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_DEVICE_INSTANCE_PER_MINUTE` | `30` | Device sign-in requests, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_DEVICE_CODE_PER_MINUTE` | `10` | Codes typed on the device page. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_DEVICE_CODE_INSTANCE_PER_MINUTE` | `30` | Codes typed on the device page, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REVOKE_PER_MINUTE` | `10` | OAuth revocations. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REVOKE_INSTANCE_PER_MINUTE` | `100` | OAuth revocations, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_PER_MINUTE` | `3` | Client registrations. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_INSTANCE_PER_MINUTE` | `30` | Client registrations, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_PER_DAY` | `50` | Client registrations per day. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_CALLBACK_PER_MINUTE` | `10` | OAuth callbacks. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_CALLBACK_INSTANCE_PER_MINUTE` | `100` | OAuth callbacks, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_METADATA_PER_MINUTE` | `30` | OAuth metadata requests. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_PUBLIC_MEDIA_INVALID_PER_MINUTE` | `20` | Invalid public media links. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_PUBLIC_MEDIA_INVALID_INSTANCE_PER_MINUTE` | `200` | Invalid public media links, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_API_401_PER_MINUTE` | `10` | Rejected API credentials. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_API_401_INSTANCE_PER_MINUTE` | `100` | Rejected API credentials, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_API_AUTHENTICATED_PER_MINUTE` | `300` | Authenticated API requests. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_API_AUTHENTICATED_INSTANCE_PER_MINUTE` | `3000` | Authenticated API requests, whole instance. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_TOTP_CONFIRM_PER_MINUTE` | `5` | Authenticator code confirmations. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_AUDIT_WINDOW` | `PT5M` | Window in which refusals are written to the audit log once per caller. | Rarely. |
| `AHEM_SECURITY_RATE_LIMIT_AUDIT_INSTANCE_PER_WINDOW` | `100` | Most refusal audit rows per window, whole instance. | Rarely. |
| `QUARKUS_RATE_LIMITER_MAX_SIZE` | `2048` | Most rate limit counters kept in memory. | Rarely. |

## Identity-aware proxy

Off by default. See [Verify the Access assertion at the origin](/docs/self-hosting/public-access/#verify-the-access-assertion-at-the-origin). Change these only when you put such a proxy in front.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_SECURITY_PROXY_ASSERTION_ENABLED` | `false` | Refuse protected paths without a signed assertion of the proxy. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_ISSUER` | empty | Team domain of the proxy. Required when enabled. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_AUDIENCES` | empty | Audience tags, comma separated. Required when enabled. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_JWKS_URI` | empty | Where the signing keys are. Empty derives it from the issuer. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_PATHS` | `/ui/*,/oauth/authorize` | Paths that need the assertion. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL` | empty | Proxy identity that may sign in as the administrator. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_CLOCK_SKEW` | `PT30S` | Tolerated clock difference. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_FETCH_TIMEOUT` | `PT5S` | Time limit of one key download. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_MIN_REFRESH_INTERVAL` | `PT30S` | Shortest time between two key downloads. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_MAX_AGE` | `PT1H` | Age after which keys are downloaded again. | Rarely. |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_HARD_MAX_AGE` | `PT24H` | Age at which old keys stop being trusted. | Rarely. |

## Token encryption (vault)

These keys protect the tokens of the connected accounts. Keep a copy outside the server: without the active key you must connect every account again.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_VAULT_PROVIDER` | `config` | Where the keys come from: config or vault-transit. | Only to use [Vault Transit](/docs/self-hosting/vault-transit/). |
| `AHEM_VAULT_KEYS_1` | required | Key version 1, 32 random bytes in base64. | Never reuse a version number. |
| `AHEM_VAULT_KEYS_2` | empty | Key version 2. | When you rotate keys. |
| `AHEM_VAULT_KEYS_3` | empty | Key version 3. | When you rotate keys. |
| `AHEM_VAULT_ACTIVE_KEY_VERSION` | `1` | Version used to encrypt. | When you rotate keys. |

## Vault Transit

Only for a server built with the Vault Transit provider.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_VAULT_TRANSIT_URL` | empty | Address of Vault or OpenBao. | Rarely. |
| `AHEM_VAULT_TRANSIT_MOUNT` | `transit` | Transit mount. | Rarely. |
| `AHEM_VAULT_TRANSIT_KEY_NAME` | `ahem` | Key name. | Rarely. |
| `AHEM_VAULT_TRANSIT_NAMESPACE` | empty | Namespace, if you use one. | Rarely. |
| `AHEM_VAULT_TRANSIT_AUTH_MOUNT` | `approle` | AppRole mount. | Rarely. |
| `AHEM_VAULT_TRANSIT_ROLE_ID` | empty | AppRole role id. | Rarely. |
| `AHEM_VAULT_TRANSIT_SECRET_ID` | empty | AppRole secret id. | Rarely. |
| `AHEM_VAULT_TRANSIT_TOKEN` | empty | Static token, instead of AppRole. | Rarely. |
| `AHEM_VAULT_TRANSIT_DERIVED` | `false` | Use key derivation. | Rarely. |

## Addresses and public media

See [Public access](/docs/self-hosting/public-access/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_PUBLIC_BASE_URL` | `http://localhost:8080` | Address you open Ahem at. OAuth callbacks and invitation links are built from it. Only your browser follows them. | When you open Ahem at another address. |
| `AHEM_PUBLIC_MEDIA_BASE_URL` | `AHEM_PUBLIC_BASE_URL` | Address Instagram downloads media from. Must be a public https origin. | When only the media is published on the internet. |
| `AHEM_PUBLIC_MEDIA_SIGNING_KEY` | required | Signs the short lived media links. | Replacing it breaks links that are still valid. |
| `AHEM_PUBLIC_MEDIA_SIGNING_KEY_FILE` | empty | File with that key. | With Docker secrets. |
| `AHEM_PUBLIC_MEDIA_TTL` | `PT15M` | How long a media link works. | Rarely. |
| `AHEM_REQUEST_MAX_BODY_SIZE` | `1M` | Largest request body, except media uploads (also [by upload URL](/docs/mcp/#upload-media)). | If a long request is refused with 413. |
| `AHEM_HTTP_BIND` | `127.0.0.1` | Host address the server is published on. | 0.0.0.0 only on a trusted network. |
| `AHEM_HTTP_PORT` | `8080` | Host port. | When 8080 is taken. |
| `QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING` | `false` | Read the client address from proxy headers. | Only behind a proxy you control. |
| `QUARKUS_HTTP_PROXY_ALLOW_X_FORWARDED` | `false` | Accept X-Forwarded headers. | Together with the previous one. |
| `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` | `127.0.0.1` | Address the proxy connects from. | To match your proxy. |
| `QUARKUS_HTTP_PROXY_X_FORWARDED_FOR_INDEX` | `1` | Which forwarded address counts, from the right. | With more than one proxy. |
| `QUARKUS_MANAGEMENT_HOST` | `127.0.0.1` | Address of the health endpoints inside the container. | So another container can probe them. |
| `QUARKUS_MANAGEMENT_PORT` | `9000` | Port of the health endpoints. | Rarely. |

## Logs

Fields, events and levels are described in [Logs and troubleshooting](/docs/self-hosting/logging/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `QUARKUS_LOG_CONSOLE_JSON_ENABLED` | `true` | JSON, one event per line. | `false` to read the log in a terminal. |
| `QUARKUS_LOG_CATEGORY__DEV_OMATHEUSMESMO_AHEM__LEVEL` | `INFO` | Level of Ahem's own code. | DEBUG while you investigate a problem. |
| `QUARKUS_LOG_CATEGORY__AHEM_ACCESS__LEVEL` | `INFO` | Level of the line per HTTP request. | WARN to keep only server failures. |
| `QUARKUS_LOG_CATEGORY__AHEM_OUTBOUND__LEVEL` | `INFO` | Level of the line per call to a network. | WARN to keep only refused calls. |
| `AHEM_LOGGING_REQUEST_ID_HEADER` | `X-Request-Id` | Header with the request id of a trusted proxy. `Cf-Ray` with the tunnel overlay. | To match your proxy. |

## Tracing

OpenTelemetry traces of the server and the MCP server. See [Traces](/docs/self-hosting/logging/#traces) for what is sent.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_TRACING_ENABLED` | `false` | Traces are made and sent. `true` or `false`, in lower case. | When you run a collector. |
| `AHEM_TRACING_ENDPOINT` | `http://localhost:4318` | Address of the OTLP collector. | With tracing on. Inside a container `localhost` is the container itself. |
| `AHEM_TRACING_PROTOCOL` | `http/protobuf` | `http/protobuf` or `grpc`. | Your collector listens only for gRPC, usually on port 4317. |
| `AHEM_TRACING_SAMPLE_RATIO` | `1.0` | Share of requests and publishing steps that are traced. A caller that sends `traceparent` decides for its own request. | Too much data for your collector. |
| `AHEM_TRACING_HEADERS` | none | `name=value` pairs, comma separated, sent to the collector. A secret. | Your collector wants a token. |
| `AHEM_TRACING_HEADERS_FILE` | none | The same, read from a file. | With Docker secrets. |

## Container and network

Read by Compose.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_IMAGE` | `ghcr.io/omatheusmesmo/ahem:0.1.0` | Server image. | To run another release, `dev` or a digest. |
| `AHEM_MAX_HEAP` | `256m` | Largest heap of the server. The container limit is 512 MB. | If the server runs out of memory. |
| `AHEM_EGRESS_SUBNET` | `172.30.251.0/28` | Compose network with a way out. | If it overlaps another network. |
| `AHEM_EDGE_SUBNET` | `172.30.250.0/29` | Network shared with the tunnel connector. | If it overlaps another network. |
| `AHEM_CLOUDFLARED_IP` | `172.30.250.2` | Fixed address of the connector. | With the previous one. |

## Retention cleanup

A background job deletes old rows. Deleted rows cannot be recovered.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_RETENTION_INTERVAL` | `PT1H` | How often it runs. | Rarely. |
| `AHEM_RETENTION_BATCH_SIZE` | `500` | Rows per transaction. | Rarely. |
| `AHEM_RETENTION_AUDIT_EVENTS` | `P180D` | Age at which audit events are deleted. | To keep a longer history. |
| `AHEM_RETENTION_UNUSED_CLIENT_AGE` | `PT24H` | Age at which an OAuth client without a grant is deleted. | Rarely. |
| `AHEM_RETENTION_MAX_UNUSED_CLIENTS` | `500` | Registration stops while this many clients have no grant. | Rarely. |
| `AHEM_RETENTION_EXPIRED_GRACE` | `P1D` | Extra time expired codes, tokens and passkey challenges are kept. | Rarely. |
| `AHEM_RETENTION_REVOKED_GRANTS` | `P30D` | Age at which revoked or expired grants are deleted. | Rarely. |
| `AHEM_RETENTION_INVITATIONS` | `P30D` | Age after expiry at which invitations are deleted. | Rarely. |
| `AHEM_RETENTION_MEDIA_PUBLISHED` | `P7D` | Media files whose publications all ended this long ago are removed. `0` keeps them. | To keep files. |
| `AHEM_RETENTION_MEDIA_UNUSED` | `P30D` | Media files that were never used are removed this long after their last upload. `0` keeps them. | To keep files. |

## Limits per user

Every user has three [limits](/docs/self-hosting/users/#limits). The instance sets the default and the most an
administrator can give.

| Variable | Default | What it does | Change it |
| --- | --- | --- | --- |
| `AHEM_LIMITS_MEDIA_BYTES` | `5G` | Stored media of a user. | When users need more room. |
| `AHEM_LIMITS_MAX_MEDIA_BYTES` | `200G` | Most media an administrator can give a user. | Rarely. |
| `AHEM_LIMITS_ACCOUNTS` | `10` | Connected accounts of a user. | Rarely. |
| `AHEM_LIMITS_MAX_ACCOUNTS` | `100` | Most accounts an administrator can give a user. | Rarely. |
| `AHEM_LIMITS_PUBLICATIONS_PER_DAY` | `50` | Publications a user schedules per UTC day. | Rarely. |
| `AHEM_LIMITS_MAX_PUBLICATIONS_PER_DAY` | `500` | Most publications per day an administrator can give a user. | Rarely. |

## Network apps

Each user can save their own developer app on the Accounts page, stored encrypted and in use without a restart. The variables below give the server a default app instead: they are optional, and a change to them needs a restart. Enable a network here only after setting its client id and secret. See [Networks](/docs/networks/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NETWORKS_X_ENABLED` | `false` | Turns X on. | Rarely. |
| `AHEM_NETWORKS_X_CLIENT_ID` | empty | Client id of your X app. | Rarely. |
| `AHEM_NETWORKS_X_CLIENT_SECRET` | empty | Client secret of your X app. | Rarely. |
| `AHEM_NETWORKS_LINKEDIN_ENABLED` | `false` | Turns LinkedIn on. | Rarely. |
| `AHEM_NETWORKS_LINKEDIN_CLIENT_ID` | empty | Client id of your LinkedIn app. | Rarely. |
| `AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET` | empty | Client secret of your LinkedIn app. | Rarely. |
| `AHEM_NETWORKS_LINKEDIN_SHARED_APP_ENABLED` | `false` | Lets users other than the administrator connect through your LinkedIn app. See [Users and invitations](/docs/self-hosting/users/). | Only if you accept the responsibility for their use of the app. |
| `AHEM_NETWORKS_INSTAGRAM_ENABLED` | `false` | Turns Instagram on. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_CLIENT_ID` | empty | Client id of your Instagram app. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET` | empty | Client secret of your Instagram app. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_SHARED_APP_ENABLED` | `false` | Lets users other than the administrator connect through your Instagram app. See [Users and invitations](/docs/self-hosting/users/). | Only if you accept the responsibility for their use of the app. |
| `AHEM_NETWORKS_YOUTUBE_ENABLED` | `false` | Turns YouTube on. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_CLIENT_ID` | empty | Client id of your YouTube app. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_CLIENT_SECRET` | empty | Client secret of your YouTube app. | Rarely. |

## X costs

Prices are in USD and are estimates that Ahem adds up. Change them when the price list of X changes. See [X](/docs/networks/x/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NETWORKS_X_PRICE_POST` | `0.015` | Estimated cost of one post. | Rarely. |
| `AHEM_NETWORKS_X_PRICE_POST_WITH_URL` | `0.20` | Estimated cost of one post with a link. | Rarely. |
| `AHEM_NETWORKS_X_PRICE_POST_READ` | `0.001` | Estimated cost of reading one of your posts. | Rarely. |
| `AHEM_NETWORKS_X_PRICE_READ` | `0.005` | Estimated cost of another read. | Rarely. |
| `AHEM_NETWORKS_X_MONTHLY_BUDGET` | no limit | Monthly estimate (UTC month) above which X publications stop and need attention. | Set it to cap your spending in Ahem. |

## LinkedIn options

See [LinkedIn](/docs/networks/linkedin/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NETWORKS_LINKEDIN_API_VERSION` | `202611` | LinkedIn API version. | When LinkedIn retires it. |
| `AHEM_NETWORKS_LINKEDIN_SCOPES` | `openid profile w_member_social` | Permissions requested. | Only with an approved analytics app. |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID` | empty | Client id of the analytics app. | Rarely. |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET` | empty | Client secret of the analytics app. | Rarely. |

## Instagram options

See [Instagram](/docs/networks/instagram/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | Graph API version. | When Meta retires it. |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic`, `instagram_business_content_publish`, `instagram_business_manage_insights` | Permissions requested (comma separated, without spaces). | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | Also show Reels in the feed. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | Frame used as cover when you give none, in milliseconds. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | How often Reel processing is checked. | Rarely. |
| `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_CAROUSEL_METRICS` | `views,reach,likes,comments,shares,saved,total_interactions,profile_visits,follows` | Metric names requested for carousels. | When Meta changes them. |
| `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_REEL_METRICS` | `views,reach,likes,comments,shares,saved,total_interactions,ig_reels_avg_watch_time` | Metric names requested for Reels. | When Meta changes them. |

## YouTube options

See [YouTube](/docs/networks/youtube/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NETWORKS_YOUTUBE_CATEGORY_ID` | `28` | Video category. | To publish in another category. |
| `AHEM_NETWORKS_YOUTUBE_DEFAULT_LANGUAGE` | empty | Language set on videos. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_UPLOAD_AHEAD` | `false` | Upload before the scheduled time. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_DAILY_CAP` | `5` | Uploads per day that Ahem allows for a channel. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_SCOPES` | `https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly` | Permissions requested. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_ANALYTICS_ENABLED` | `false` | Also ask for the analytics read permission. | To get analytics numbers. |
| `AHEM_NETWORKS_YOUTUBE_CHUNK_SIZE_BYTES` | `8388608` | Size of one upload part. | Rarely. |
| `AHEM_NETWORKS_YOUTUBE_PROCESSING_POLL_INTERVAL` | `10s` | How often processing is checked. | Rarely. |

## Media and kits

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_MEDIA_ROOT` | `/data/media` | Folder of the media files, on the data volume. | Keep it on the volume. |
| `AHEM_MEDIA_UPLOADS_DIR` | `/data/media/.uploads` | Folder for uploads in progress. | Rarely. |
| `AHEM_MEDIA_UPLOAD_TICKET_TTL` | `PT15M` | How long the [upload URL](/docs/mcp/#upload-media) of an agent is accepted. | Rarely. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | Background when a PNG becomes a JPEG. | Rarely. |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG quality, 0 to 1. | Rarely. |
| `AHEM_MEDIA_MIN_FREE_SPACE` | `5G` | Free space kept on the media volume. Uploads that would leave less are refused. `0` turns it off. | On a small or shared disk. |
| `AHEM_KITS_ROOT` | `/data/kits` | Server folder that the Import page reads [kits](/docs/kit-format/) from. | Rarely. |

## Publishing, calendar and metrics

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_APPROVAL_REQUIRED` | `true` | Nothing is sent without approval. LinkedIn and Instagram always need it. | Keep it on. |
| `AHEM_SCHEDULER_POLL_INTERVAL` | `5s` | How often due publications are looked for. | Rarely. |
| `AHEM_SCHEDULER_MAX_LATENESS` | `2h` | A publication later than this is not sent and needs attention. | To allow a longer outage. |
| `AHEM_SCHEDULER_MAX_ATTEMPTS` | `5` | Attempts of a step that fails for a passing reason. Also the failed token refreshes in a row before account health reads `REFRESH_FAILING`. | Rarely. |
| `AHEM_SCHEDULER_MAX_WAITS` | `60` | Times a step may wait for a network to finish processing. | Rarely. |
| `AHEM_SCHEDULER_PER_OWNER_BATCH_SIZE` | `4` | How many publications of one user a single tick claims. | Rarely. |
| `AHEM_PUBLISHING_GRACE_PERIOD` | `PT2M` | [Cancel window](/docs/self-hosting/#cancel-window) before publish now, a retry, or an approval given after the slot or less than this period before it goes out. `0` disables it. | To have more or less time to stop a publication. |
| `AHEM_PUBLISHING_DAILY_CAP_PER_ACCOUNT` | `10` | Daily cap for a network without its own. | Rarely. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X` | `30` | Most posts per X account in 24 hours. | To be more careful, within the platform limits. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_LINKEDIN` | `5` | Same for LinkedIn. | Rarely. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Same for Instagram. | Rarely. |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE` | `5` | Same for YouTube. | Rarely. |
| `AHEM_CALENDAR_MIN_LEAD_TIME` | `5m` | Lead time the calendar rule asks for. | Rarely. |
| `AHEM_CALENDAR_RULES_MAX_PER_NETWORK_PER_DAY` | `ERROR` | Severity of the rule on posts per network per day: ERROR, WARNING, INFO or OFF. | To stop it from blocking approval. |
| `AHEM_CALENDAR_RULES_QUIET_WEEKDAY` | `ERROR` | Severity of the rule on [quiet weekdays](/docs/calendar-rules/) of a series: ERROR, WARNING, INFO or OFF. | To warn instead of block. |
| `AHEM_AGENDA_DEFAULT_LANG` | `pt` | Agenda language: pt or en. | For an English agenda. |
| `AHEM_METRICS_COLLECT_AFTER` | `48h` | Main moment to collect metrics after publishing. | Rarely. |
| `AHEM_METRICS_EXTRA_CHECKPOINTS` | `24h,7d` | More moments to collect. | Rarely. |
| `AHEM_METRICS_POLL_INTERVAL` | `15m` | How often due metrics are looked for. | Rarely. |
| `AHEM_METRICS_RECONFIRMATION_INTERVAL` | `24h` | How often stored YouTube data is confirmed again. | Rarely. |
| `AHEM_METRICS_RETRY_BASE_BACKOFF` | `15m` | First wait after a failed collection. | Rarely. |
| `AHEM_METRICS_RETRY_MAX_BACKOFF` | `6h` | Longest wait. | Rarely. |
| `AHEM_METRICS_BATCH_SIZE` | `50` | Publications per run. | Rarely. |

## Timeouts and circuit breakers

They protect the calls to the networks. Change them when a slow line makes uploads fail.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_RESILIENCE_TIMEOUT` | `PT60S` | Time limit of a publishing step. | Rarely. |
| `AHEM_RESILIENCE_UPLOAD_TIMEOUT` | `PT180S` | Time limit of an upload step. | Rarely. |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_REQUEST_VOLUME_THRESHOLD` | `6` | Calls looked at before a circuit can open. | Rarely. |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_FAILURE_RATIO` | `0.5` | Share of failures that opens it. | Rarely. |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_DELAY` | `PT30S` | How long it stays open. | Rarely. |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_SUCCESS_THRESHOLD` | `2` | Successes that close it. | Rarely. |
| `AHEM_RESILIENCE_SHUTDOWN_TIMEOUT` | `PT15S` | Time given to running publications when the server stops. | Rarely. |

## Notifications and alerts

See [Security alerts and audit log](/docs/self-hosting/security-alerts/).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_NOTIFY_WEBHOOK_URL` | empty | Address told about published, failed and needs attention, and about [connections that end soon](/docs/networks/#when-a-connection-ends). | To be notified. |
| `AHEM_NOTIFY_WEBHOOK_SECRET` | empty | Signs the webhook requests. | With a webhook. |
| `AHEM_NOTIFY_WEBHOOK_TIMEOUT` | `PT5S` | Time limit of one delivery. | Rarely. |
| `AHEM_OAUTH_WARNING_WINDOW` | `P7D` | How long before a connection ends that only you can renew Ahem starts to warn. | To be warned earlier or later. |
| `AHEM_NOTIFY_ALERTS_ENABLED` | `true` | Also send security alerts to the webhook. | Rarely. |
| `AHEM_NOTIFY_ALERTS_ACTIONS` | see the example file | Audit actions that raise an alert. | To get fewer or more alerts. |
| `AHEM_NOTIFY_ALERTS_QUEUE_CAPACITY` | `100` | Alerts waiting to be sent. | Rarely. |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_THRESHOLD` | `5` | Failed sign-ins that raise an alert. | Rarely. |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_WINDOW` | `PT15M` | Time in which they are counted. | Rarely. |
| `AHEM_NOTIFY_ALERTS_NEW_ADDRESS_LOOKBACK` | `P30D` | How far back an address counts as known. | Rarely. |

## MCP server

For [`ahem-mcp`](/docs/mcp/), a separate program.

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_MCP_HTTP_PORT` | `8081` | Port of a binary run without Compose. Compose does not use it. | Rarely. |
| `AHEM_MCP_SERVER_URL` | `http://localhost:8080` | Address of the server announced to OAuth clients. Compose sets the value of `AHEM_PUBLIC_BASE_URL`. | For OAuth, with a binary. |
| `AHEM_MCP_API_URL` | `AHEM_MCP_SERVER_URL` | Address a binary run without Compose calls. Compose sets http://ahem:8080. | When it differs from the announced one. |
| `AHEM_MCP_ALLOW_APPROVAL` | `false` | Lets an agent approve after your confirmation, also while scheduling. | Only if you accept that risk. |
| `AHEM_MCP_PUBLIC_BASE_URL` | empty | Address MCP clients use, behind a proxy. | Rarely. |
| `AHEM_MCP_IMAGE` | `ghcr.io/omatheusmesmo/ahem-mcp:0.1.0` | Image for Compose. | To run another release, `dev` or a digest. |
| `AHEM_MCP_MAX_HEAP` | `64m` | Largest heap. | Rarely. |
| `AHEM_MCP_PORT` | `8081` | Host port, with `deploy/compose.mcp-port.yaml`. | Rarely. |

## CLI and MCP behind a proxy

Read by the `ahem` CLI and an `ahem-mcp` binary in their own environment. Compose does not pass them: in the stack `ahem-mcp` calls the server directly. See [CLI and MCP clients behind a proxy](/docs/self-hosting/public-access/#cli-and-mcp-clients-behind-a-proxy).

| Variable | Default | Meaning | When to change |
| --- | --- | --- | --- |
| `AHEM_PROXY_HEADERS` | empty | Names of the extra headers to send. | Rarely. |
| `AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_ID` | empty | Value of one such header, here CF-Access-Client-Id. | Rarely. |
| `AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_SECRET` | empty | Value of CF-Access-Client-Secret. | Rarely. |
| `AHEM_PROXY_TOKEN_HEADER` | empty | Header that carries a short lived token. | Rarely. |
| `AHEM_PROXY_TOKEN_COMMAND` | empty | Command that prints the token. | Rarely. |
| `AHEM_PROXY_TOKEN_TIMEOUT_SECONDS` | empty | Time limit of that command. | Rarely. |
