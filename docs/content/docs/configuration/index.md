---
title: Configuration reference
description: Every environment variable of deploy/.env.example, with its default.
---

Settings are environment variables. With Compose you write them in `deploy/.env`, which starts as a copy of
`deploy/.env.example`, and then run `docker compose -f deploy/compose.yaml up -d` again.

## Read this first: not every variable reaches the server

`deploy/compose.yaml` passes only the variables that it lists to the containers. The **Compose** column says:

- **yes:** setting it in `deploy/.env` works.
- **override:** setting it in `deploy/.env` alone does nothing. Pass it in a second Compose file.
- **not the server:** it belongs to the CLI or to `ahem-mcp`.

For example, to change `AHEM_SECURITY_SESSION_IDLE_TIMEOUT`, create `deploy/compose.local.yaml`:

```yaml
services:
  ahem:
    environment:
      AHEM_SECURITY_SESSION_IDLE_TIMEOUT: ${AHEM_SECURITY_SESSION_IDLE_TIMEOUT:-PT30M}
```

Then name both files every time you use Compose:

```shell
docker compose -f deploy/compose.yaml -f deploy/compose.local.yaml up -d
```

In the Default column, **required** means the stack does not work without a value, and **empty** means the
feature is off or nothing is set.

## Database

See [Database roles](/docs/self-hosting/database-roles/) for the two role setup. Compose reads these and builds the connection from them.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `POSTGRES_PASSWORD` | required | Password of the database owner. | Set once, before the first start. | yes |
| `POSTGRES_PASSWORD_FILE` | empty | File with that password, instead of the value. | With Docker secrets. | yes |
| `POSTGRES_DB` | `ahem` | Database name. | Rarely. | yes |
| `POSTGRES_USER` | `ahem` | Database owner. | Rarely. | yes |
| `AHEM_DB_RUNTIME_USER` | empty | Second role, with fewer rights, for the running server. | Recommended. | yes |
| `AHEM_DB_RUNTIME_PASSWORD` | empty | Password of the runtime role. | With the runtime role. | yes |
| `AHEM_DB_RUNTIME_PASSWORD_FILE` | empty | File with that password. | With Docker secrets. | yes |
| `AHEM_DB_MIGRATION_PASSWORD_FILE` | empty | File with the password of the role that runs migrations. | With Docker secrets and two roles. | yes |

## First sign-in and accounts

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_BOOTSTRAP_API_KEY` | empty | First API key, with the admin role, registered while there is no key yet. | Set for the first start, then revoke it and remove it. | yes |
| `AHEM_ADMIN_USERNAME` | `admin` | Web UI administrator, stored at the first start. | Before the first start. | yes |
| `AHEM_ADMIN_PASSWORD_HASH` | empty | Argon2id hash of the administrator password. Nobody can sign in while it is empty. | Before the first start. Keep the single quotes. | yes |
| `AHEM_ADMIN_EMAIL` | empty | E-mail of the administrator, stored while the account has none. | When you use an identity-aware proxy. | yes |
| `AHEM_INVITATIONS_TTL` | `P7D` | How long an invitation link works (PT5M to P30D). | To give people more or less time. | yes |
| `AHEM_USERS_DELETION_RETRY_EVERY` | `1m` | How often an unfinished user deletion is tried again. See [Users and invitations](/docs/self-hosting/users/). | Rarely. | override |
| `AHEM_USERS_DELETION_REVOCATION_DEADLINE` | `24h` | How long a deletion waits for an unavailable vault before it removes a token without revoking it at the network. | Rarely. | override |
| `AHEM_SESSION_ENCRYPTION_KEY` | required | Encrypts the web session cookie. At least 32 characters. | Changing it signs everyone out. | yes |
| `AHEM_SESSION_ENCRYPTION_KEY_FILE` | empty | File with that key. | With Docker secrets. | yes |

## Sign-in security

Durations are ISO-8601, for example PT15M is 15 minutes and P7D is 7 days.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_SECURITY_PASSWORD_MIN_LENGTH` | `20` | Shortest password accepted. | To require longer passwords. | yes |
| `AHEM_SECURITY_TOTP_REQUIRED` | `true` | Users must use an authenticator app. | Keep it on. | override |
| `AHEM_SECURITY_TOTP_ISSUER` | `Ahem` | Name shown in the authenticator app. | To tell instances apart. | override |
| `AHEM_SECURITY_LOCKOUT_MAX_ATTEMPTS` | `5` | Failures before a lock or throttle. | Rarely. | override |
| `AHEM_SECURITY_LOCKOUT_DURATION` | `PT15M` | How long it lasts. | Rarely. | override |
| `AHEM_SECURITY_LOCKOUT_BASE_DELAY` | `PT0S` | Pause added after a failure. | To slow down guessing further. | override |
| `AHEM_SECURITY_SESSION_IDLE_TIMEOUT` | `PT30M` | Web session ends after this long without use. | To sign out sooner or later. | override |
| `AHEM_SECURITY_SESSION_ABSOLUTE_TIMEOUT` | `PT12H` | Web session ends after this long in any case. | To sign out sooner or later. | override |
| `AHEM_SECURITY_STEP_UP_MAX_AGE` | `PT15M` | How long a second factor check counts for approve, publish now and retry. | To be asked more or less often. | override |
| `AHEM_SECURITY_STEP_UP_BULK_APPROVE_THRESHOLD` | `5` | The REST bulk approve asks for a code above this many ids, and always for a series. | Rarely. | override |
| `AHEM_SECURITY_API_KEY_STALE_WARNING_DAYS` | `90` | Keys unused for this many days are flagged on the Access page. | To review keys sooner. | override |
| `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED` | `true` | Lets OAuth clients register themselves. | Set false when you only use API keys. | yes |

## Rate limits

Raise a limit only when a normal use of yours hits it. The surfaces are described in [Public access](/docs/self-hosting/public-access/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE` | `5` | Sign-in attempts. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_LOGIN_INSTANCE_PER_MINUTE` | `50` | Sign-in attempts, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_UI_ANONYMOUS_PER_MINUTE` | `30` | Web pages without a session. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_TOKEN_PER_MINUTE` | `10` | OAuth token requests. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_TOKEN_INSTANCE_PER_MINUTE` | `100` | OAuth token requests, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REVOKE_PER_MINUTE` | `10` | OAuth revocations. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REVOKE_INSTANCE_PER_MINUTE` | `100` | OAuth revocations, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_PER_MINUTE` | `3` | Client registrations. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_INSTANCE_PER_MINUTE` | `30` | Client registrations, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_REGISTER_PER_DAY` | `50` | Client registrations per day. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_CALLBACK_PER_MINUTE` | `10` | OAuth callbacks. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_CALLBACK_INSTANCE_PER_MINUTE` | `100` | OAuth callbacks, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_OAUTH_METADATA_PER_MINUTE` | `30` | OAuth metadata requests. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_PUBLIC_MEDIA_INVALID_PER_MINUTE` | `20` | Invalid public media links. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_PUBLIC_MEDIA_INVALID_INSTANCE_PER_MINUTE` | `200` | Invalid public media links, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_API_401_PER_MINUTE` | `10` | Rejected API credentials. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_API_401_INSTANCE_PER_MINUTE` | `100` | Rejected API credentials, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_API_AUTHENTICATED_PER_MINUTE` | `300` | Authenticated API requests. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_API_AUTHENTICATED_INSTANCE_PER_MINUTE` | `3000` | Authenticated API requests, whole instance. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_TOTP_CONFIRM_PER_MINUTE` | `5` | Authenticator code confirmations. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_AUDIT_WINDOW` | `PT5M` | Window in which refusals are written to the audit log once per caller. | Rarely. | yes |
| `AHEM_SECURITY_RATE_LIMIT_AUDIT_INSTANCE_PER_WINDOW` | `100` | Most refusal audit rows per window, whole instance. | Rarely. | yes |
| `QUARKUS_RATE_LIMITER_MAX_SIZE` | `2048` | Most rate limit counters kept in memory. | Rarely. | yes |

## Identity-aware proxy

Off by default. See [Verify the Access assertion at the origin](/docs/self-hosting/public-access/#verify-the-access-assertion-at-the-origin). Change these only when you put such a proxy in front.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_SECURITY_PROXY_ASSERTION_ENABLED` | `false` | Refuse protected paths without a signed assertion of the proxy. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_ISSUER` | empty | Team domain of the proxy. Required when enabled. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_AUDIENCES` | empty | Audience tags, comma separated. Required when enabled. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_JWKS_URI` | empty | Where the signing keys are. Empty derives it from the issuer. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_PATHS` | `/ui/*,/oauth/authorize` | Paths that need the assertion. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL` | empty | Proxy identity that may sign in as the administrator. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_CLOCK_SKEW` | `PT30S` | Tolerated clock difference. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_FETCH_TIMEOUT` | `PT5S` | Time limit of one key download. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_MIN_REFRESH_INTERVAL` | `PT30S` | Shortest time between two key downloads. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_MAX_AGE` | `PT1H` | Age after which keys are downloaded again. | Rarely. | yes |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_HARD_MAX_AGE` | `PT24H` | Age at which old keys stop being trusted. | Rarely. | yes |

## Token encryption (vault)

These keys protect the tokens of the connected accounts. Keep a copy outside the server: without the active key you must connect every account again.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_VAULT_PROVIDER` | `config` | Where the keys come from: config or vault-transit. | Only to use [Vault Transit](/docs/self-hosting/vault-transit/). | override |
| `AHEM_VAULT_KEYS_1` | required | Key version 1, 32 random bytes in base64. | Never reuse a version number. | yes |
| `AHEM_VAULT_KEYS_2` | empty | Key version 2. | When you rotate keys. | yes |
| `AHEM_VAULT_KEYS_3` | empty | Key version 3. | When you rotate keys. | yes |
| `AHEM_VAULT_ACTIVE_KEY_VERSION` | `1` | Version used to encrypt. | When you rotate keys. | yes |

## Vault Transit

Only for a server built with the Vault Transit provider.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_VAULT_TRANSIT_URL` | empty | Address of Vault or OpenBao. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_MOUNT` | `transit` | Transit mount. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_KEY_NAME` | `ahem` | Key name. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_NAMESPACE` | empty | Namespace, if you use one. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_AUTH_MOUNT` | `approle` | AppRole mount. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_ROLE_ID` | empty | AppRole role id. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_SECRET_ID` | empty | AppRole secret id. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_TOKEN` | empty | Static token, instead of AppRole. | Rarely. | override |
| `AHEM_VAULT_TRANSIT_DERIVED` | `false` | Use key derivation. | Rarely. | override |

## Addresses and public media

See [Public access](/docs/self-hosting/public-access/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_PUBLIC_BASE_URL` | `http://localhost:8080` | Address networks use to reach Ahem. Instagram needs https. | When you connect a network from outside this machine. | yes |
| `AHEM_PUBLIC_MEDIA_SIGNING_KEY` | required | Signs the short lived media links. | Replacing it breaks links that are still valid. | yes |
| `AHEM_PUBLIC_MEDIA_SIGNING_KEY_FILE` | empty | File with that key. | With Docker secrets. | yes |
| `AHEM_PUBLIC_MEDIA_TTL` | `PT15M` | How long a media link works. | Rarely. | yes |
| `AHEM_REQUEST_MAX_BODY_SIZE` | `1M` | Largest request body, except media uploads. | If a long request is refused with 413. | yes |
| `AHEM_HTTP_BIND` | `127.0.0.1` | Host address the server is published on. | 0.0.0.0 only on a trusted network. | yes |
| `AHEM_HTTP_PORT` | `8080` | Host port. | When 8080 is taken. | yes |
| `QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING` | `false` | Read the client address from proxy headers. | Only behind a proxy you control. | yes |
| `QUARKUS_HTTP_PROXY_ALLOW_X_FORWARDED` | `false` | Accept X-Forwarded headers. | Together with the previous one. | yes |
| `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` | `127.0.0.1` | Address the proxy connects from. | To match your proxy. | yes |
| `QUARKUS_HTTP_PROXY_X_FORWARDED_FOR_INDEX` | `1` | Which forwarded address counts, from the right. | With more than one proxy. | yes |
| `QUARKUS_MANAGEMENT_HOST` | `127.0.0.1` | Address of the health endpoints inside the container. | So another container can probe them. | yes |
| `QUARKUS_MANAGEMENT_PORT` | `9000` | Port of the health endpoints. | Rarely. | yes |

## Container and network

Read by Compose.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_IMAGE` | `ghcr.io/omatheusmesmo/ahem:dev` | Server image. | To pin a release or a digest. | yes |
| `AHEM_MAX_HEAP` | `256m` | Largest heap of the server. The container limit is 512 MB. | If the server runs out of memory. | yes |
| `AHEM_EGRESS_SUBNET` | `172.30.251.0/28` | Compose network with a way out. | If it overlaps another network. | yes |
| `AHEM_EDGE_SUBNET` | `172.30.250.0/29` | Network shared with the tunnel connector. | If it overlaps another network. | yes |
| `AHEM_CLOUDFLARED_IP` | `172.30.250.2` | Fixed address of the connector. | With the previous one. | yes |

## Retention cleanup

A background job deletes old rows. Deleted rows cannot be recovered.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_RETENTION_INTERVAL` | `PT1H` | How often it runs. | Rarely. | yes |
| `AHEM_RETENTION_BATCH_SIZE` | `500` | Rows per transaction. | Rarely. | yes |
| `AHEM_RETENTION_AUDIT_EVENTS` | `P180D` | Age at which audit events are deleted. | To keep a longer history. | yes |
| `AHEM_RETENTION_UNUSED_CLIENT_AGE` | `PT24H` | Age at which an OAuth client without a grant is deleted. | Rarely. | yes |
| `AHEM_RETENTION_MAX_UNUSED_CLIENTS` | `500` | Registration stops while this many clients have no grant. | Rarely. | yes |
| `AHEM_RETENTION_EXPIRED_GRACE` | `P1D` | Extra time expired codes and tokens are kept. | Rarely. | yes |
| `AHEM_RETENTION_REVOKED_GRANTS` | `P30D` | Age at which revoked or expired grants are deleted. | Rarely. | yes |
| `AHEM_RETENTION_INVITATIONS` | `P30D` | Age after expiry at which invitations are deleted. | Rarely. | yes |

## Network apps

Enable a network only after setting its client id and secret. See [Networks](/docs/networks/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NETWORKS_X_ENABLED` | `false` | Turns X on. | Rarely. | yes |
| `AHEM_NETWORKS_X_CLIENT_ID` | empty | Client id of your X app. | Rarely. | yes |
| `AHEM_NETWORKS_X_CLIENT_SECRET` | empty | Client secret of your X app. | Rarely. | yes |
| `AHEM_NETWORKS_LINKEDIN_ENABLED` | `false` | Turns LinkedIn on. | Rarely. | yes |
| `AHEM_NETWORKS_LINKEDIN_CLIENT_ID` | empty | Client id of your LinkedIn app. | Rarely. | yes |
| `AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET` | empty | Client secret of your LinkedIn app. | Rarely. | yes |
| `AHEM_NETWORKS_LINKEDIN_SHARED_APP_ENABLED` | `false` | Lets users other than the administrator connect through your LinkedIn app. See [Users and invitations](/docs/self-hosting/users/). | Only if you accept the responsibility for their use of the app. | yes |
| `AHEM_NETWORKS_INSTAGRAM_ENABLED` | `false` | Turns Instagram on. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_CLIENT_ID` | empty | Client id of your Instagram app. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_CLIENT_SECRET` | empty | Client secret of your Instagram app. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_SHARED_APP_ENABLED` | `false` | Lets users other than the administrator connect through your Instagram app. See [Users and invitations](/docs/self-hosting/users/). | Only if you accept the responsibility for their use of the app. | yes |
| `AHEM_NETWORKS_YOUTUBE_ENABLED` | `false` | Turns YouTube on. | Rarely. | yes |
| `AHEM_NETWORKS_YOUTUBE_CLIENT_ID` | empty | Client id of your YouTube app. | Rarely. | yes |
| `AHEM_NETWORKS_YOUTUBE_CLIENT_SECRET` | empty | Client secret of your YouTube app. | Rarely. | yes |

## X costs

Prices are in USD and are estimates that Ahem adds up. Change them when the price list of X changes. See [X](/docs/networks/x/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NETWORKS_X_PRICE_POST` | `0.015` | Estimated cost of one post. | Rarely. | override |
| `AHEM_NETWORKS_X_PRICE_POST_WITH_URL` | `0.20` | Estimated cost of one post with a link. | Rarely. | override |
| `AHEM_NETWORKS_X_PRICE_POST_READ` | `0.001` | Estimated cost of reading one of your posts. | Rarely. | override |
| `AHEM_NETWORKS_X_PRICE_READ` | `0.005` | Estimated cost of another read. | Rarely. | override |
| `AHEM_NETWORKS_X_MONTHLY_BUDGET` | no limit | Monthly estimate (UTC month) above which X publications stop and need attention. | Set it to cap your spending in Ahem. | override |

## LinkedIn options

See [LinkedIn](/docs/networks/linkedin/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NETWORKS_LINKEDIN_API_VERSION` | `202611` | LinkedIn API version. | When LinkedIn retires it. | override |
| `AHEM_NETWORKS_LINKEDIN_SCOPES` | `openid profile w_member_social` | Permissions requested. | Only with an approved analytics app. | override |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID` | empty | Client id of the analytics app. | Rarely. | override |
| `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET` | empty | Client secret of the analytics app. | Rarely. | override |

## Instagram options

See [Instagram](/docs/networks/instagram/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NETWORKS_INSTAGRAM_API_VERSION` | `v27.0` | Graph API version. | When Meta retires it. | yes |
| `AHEM_NETWORKS_INSTAGRAM_SCOPES` | `instagram_business_basic`, `instagram_business_content_publish`, `instagram_business_manage_insights` | Permissions requested (comma separated, without spaces). | Rarely. | override |
| `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` | `true` | Also show Reels in the feed. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` | `0` | Frame used as cover when you give none, in milliseconds. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` | `1m` | How often Reel processing is checked. | Rarely. | yes |
| `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_CAROUSEL_METRICS` | `views,reach,likes,comments,shares,saved,total_interactions,profile_visits,follows` | Metric names requested for carousels. | When Meta changes them. | override |
| `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_REEL_METRICS` | `views,reach,likes,comments,shares,saved,total_interactions,ig_reels_avg_watch_time` | Metric names requested for Reels. | When Meta changes them. | override |

## YouTube options

See [YouTube](/docs/networks/youtube/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NETWORKS_YOUTUBE_CATEGORY_ID` | `28` | Video category. | To publish in another category. | override |
| `AHEM_NETWORKS_YOUTUBE_DEFAULT_LANGUAGE` | empty | Language set on videos. | Rarely. | override |
| `AHEM_NETWORKS_YOUTUBE_UPLOAD_AHEAD` | `false` | Upload before the scheduled time. | Rarely. | override |
| `AHEM_NETWORKS_YOUTUBE_DAILY_CAP` | `5` | Uploads per day that Ahem allows for a channel. | Rarely. | override |
| `AHEM_NETWORKS_YOUTUBE_SCOPES` | `https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly` | Permissions requested. | Rarely. | override |
| `AHEM_NETWORKS_YOUTUBE_ANALYTICS_ENABLED` | `false` | Also ask for the analytics read permission. | To get analytics numbers. | override |
| `AHEM_NETWORKS_YOUTUBE_CHUNK_SIZE_BYTES` | `8388608` | Size of one upload part. | Rarely. | override |
| `AHEM_NETWORKS_YOUTUBE_PROCESSING_POLL_INTERVAL` | `10s` | How often processing is checked. | Rarely. | override |

## Media and kits

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_MEDIA_ROOT` | `/data/media` | Folder of the media files, on the data volume. | Keep it on the volume. | yes |
| `AHEM_MEDIA_UPLOADS_DIR` | `/data/media/.uploads` | Folder for uploads in progress. | Rarely. | yes |
| `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` | `#FFFFFF` | Background when a PNG becomes a JPEG. | Rarely. | yes |
| `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` | `0.92` | JPEG quality, 0 to 1. | Rarely. | yes |
| `AHEM_KITS_ROOT` | `/data/kits` | Server folder that the Import page reads [kits](/docs/kit-format/) from. | Rarely. | override |

## Publishing, calendar and metrics

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_APPROVAL_REQUIRED` | `true` | Nothing is sent without approval. LinkedIn and Instagram always need it. | Keep it on. | override |
| `AHEM_SCHEDULER_POLL_INTERVAL` | `5s` | How often due publications are looked for. | Rarely. | override |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_X` | `30` | Most posts per X account in 24 hours. | To be more careful, within the platform limits. | override |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_LINKEDIN` | `5` | Same for LinkedIn. | Rarely. | override |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_INSTAGRAM` | `10` | Same for Instagram. | Rarely. | override |
| `AHEM_PUBLISHING_NETWORK_DAILY_CAPS_YOUTUBE` | `5` | Same for YouTube. | Rarely. | override |
| `AHEM_CALENDAR_MIN_LEAD_TIME` | `5m` | Lead time the calendar rule asks for. | Rarely. | override |
| `AHEM_CALENDAR_RULES_MAX_PER_NETWORK_PER_DAY` | `ERROR` | Severity of the rule on posts per network per day: ERROR, WARNING, INFO or OFF. | To stop it from blocking approval. | override |
| `AHEM_AGENDA_DEFAULT_LANG` | `pt` | Agenda language: pt or en. | For an English agenda. | override |
| `AHEM_METRICS_COLLECT_AFTER` | `48h` | Main moment to collect metrics after publishing. | Rarely. | override |
| `AHEM_METRICS_EXTRA_CHECKPOINTS` | `24h,7d` | More moments to collect. | Rarely. | override |
| `AHEM_METRICS_POLL_INTERVAL` | `15m` | How often due metrics are looked for. | Rarely. | override |
| `AHEM_METRICS_RECONFIRMATION_INTERVAL` | `24h` | How often stored YouTube data is confirmed again. | Rarely. | override |
| `AHEM_METRICS_RETRY_BASE_BACKOFF` | `15m` | First wait after a failed collection. | Rarely. | override |
| `AHEM_METRICS_RETRY_MAX_BACKOFF` | `6h` | Longest wait. | Rarely. | override |
| `AHEM_METRICS_BATCH_SIZE` | `50` | Publications per run. | Rarely. | override |

## Timeouts and circuit breakers

They protect the calls to the networks. Change them when a slow line makes uploads fail.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_RESILIENCE_TIMEOUT` | `PT60S` | Time limit of a publishing step. | Rarely. | override |
| `AHEM_RESILIENCE_UPLOAD_TIMEOUT` | `PT180S` | Time limit of an upload step. | Rarely. | override |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_REQUEST_VOLUME_THRESHOLD` | `6` | Calls looked at before a circuit can open. | Rarely. | override |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_FAILURE_RATIO` | `0.5` | Share of failures that opens it. | Rarely. | override |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_DELAY` | `PT30S` | How long it stays open. | Rarely. | override |
| `AHEM_RESILIENCE_CIRCUIT_BREAKER_SUCCESS_THRESHOLD` | `2` | Successes that close it. | Rarely. | override |
| `AHEM_RESILIENCE_SHUTDOWN_TIMEOUT` | `PT15S` | Time given to running publications when the server stops. | Rarely. | override |

## Notifications and alerts

See [Security alerts and audit log](/docs/self-hosting/security-alerts/).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_NOTIFY_WEBHOOK_URL` | empty | Address told about published, failed and needs attention. | To be notified. | yes |
| `AHEM_NOTIFY_WEBHOOK_SECRET` | empty | Signs the webhook requests. | With a webhook. | yes |
| `AHEM_NOTIFY_WEBHOOK_TIMEOUT` | `PT5S` | Time limit of one delivery. | Rarely. | yes |
| `AHEM_NOTIFY_ALERTS_ENABLED` | `true` | Also send security alerts to the webhook. | Rarely. | yes |
| `AHEM_NOTIFY_ALERTS_ACTIONS` | see the example file | Audit actions that raise an alert. | To get fewer or more alerts. | yes |
| `AHEM_NOTIFY_ALERTS_QUEUE_CAPACITY` | `100` | Alerts waiting to be sent. | Rarely. | yes |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_THRESHOLD` | `5` | Failed sign-ins that raise an alert. | Rarely. | yes |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_WINDOW` | `PT15M` | Time in which they are counted. | Rarely. | yes |
| `AHEM_NOTIFY_ALERTS_NEW_ADDRESS_LOOKBACK` | `P30D` | How far back an address counts as known. | Rarely. | yes |

## MCP server

For [`ahem-mcp`](/docs/mcp/), a separate program.

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_MCP_HTTP_PORT` | `8081` | Port of a binary run without Compose. | Rarely. | not the server |
| `AHEM_MCP_SERVER_URL` | `http://localhost:8080` | Where `ahem-mcp` finds the server. Compose sets http://ahem:8080. | Rarely. | not the server |
| `AHEM_MCP_ALLOW_APPROVAL` | `false` | Lets an agent approve after your confirmation. | Only if you accept that risk. | yes |
| `AHEM_MCP_PUBLIC_BASE_URL` | empty | Address MCP clients use, behind a proxy. | Rarely. | yes |
| `AHEM_MCP_IMAGE` | `ghcr.io/omatheusmesmo/ahem-mcp:dev` | Image for Compose. | To pin a version. | yes |
| `AHEM_MCP_MAX_HEAP` | `64m` | Largest heap. | Rarely. | yes |
| `AHEM_MCP_PORT` | `8081` | Host port, with `deploy/compose.mcp-port.yaml`. | Rarely. | yes |

## CLI and MCP behind a proxy

Read by the `ahem` CLI and `ahem-mcp` in their own environment, not by the server. See [CLI and MCP clients behind a proxy](/docs/self-hosting/public-access/#cli-and-mcp-clients-behind-a-proxy).

| Variable | Default | Meaning | When to change | Compose |
| --- | --- | --- | --- | --- |
| `AHEM_PROXY_HEADERS` | empty | Names of the extra headers to send. | Rarely. | not the server |
| `AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_ID` | empty | Value of one such header, here CF-Access-Client-Id. | Rarely. | not the server |
| `AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_SECRET` | empty | Value of CF-Access-Client-Secret. | Rarely. | not the server |
| `AHEM_PROXY_TOKEN_HEADER` | empty | Header that carries a short lived token. | Rarely. | not the server |
| `AHEM_PROXY_TOKEN_COMMAND` | empty | Command that prints the token. | Rarely. | not the server |
| `AHEM_PROXY_TOKEN_TIMEOUT_SECONDS` | empty | Time limit of that command. | Rarely. | not the server |

## Settings that are not in the example file

These are some other settings that these docs mention. All of them need an override file with Compose.

| Variable | Default | Meaning |
| --- | --- | --- |
| `AHEM_SCHEDULER_MAX_LATENESS` | `2h` | A publication later than this is not sent and needs attention. |
| `AHEM_SCHEDULER_MAX_ATTEMPTS` | `5` | Attempts of a step that fails for a passing reason. |
| `AHEM_SCHEDULER_MAX_WAITS` | `60` | Times a step may wait for the network to finish processing. |
| `AHEM_PUBLISHING_DAILY_CAP_PER_ACCOUNT` | `10` | Daily cap for a network without its own. |
