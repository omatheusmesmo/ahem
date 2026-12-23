<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/public/images/ahem-logo-dark.svg">
    <img src="docs/public/images/ahem-logo.svg" alt="Ahem" height="56">
  </picture>
</h1>

Ahem is a self-hosted social publishing service for your own accounts, built for both humans and agents. One core, four front doors: a web UI and a CLI for drafting, scheduling, reviewing and publishing directly, plus a REST API and an MCP server so agents can draft and schedule while humans keep final approval. It targets Quarkus 4 and Java 25, and is built to run as a GraalVM (Mandrel) native executable in a small container on `linux/arm64` (a home lab Orange Pi 5 with 8 GB of RAM is the reference) and `linux/amd64`.

## Modules

| Module | What it is |
| --- | --- |
| `ahem-api` | Request and response records shared by the server and the CLI. No Quarkus runtime dependency. |
| `ahem-kit` | Pure Java library for the content kit scanner. No Quarkus. |
| `ahem-password` | Pure Java password policy and Argon2id PHC hashing, shared by `ahem-server` and `ahem-cli`. No Quarkus. |
| `ahem-tracing` | Optional OpenTelemetry tracing of `ahem-server` and `ahem-mcp`, off by default. |
| `ahem-client` | What `ahem-cli` and `ahem-mcp` share: proxy credentials (extra headers, token command, sign-in page detection) and REST interfaces. No Quarkus runtime. |
| `ahem-vault-spi` | Pluggable `KeyProvider` port and exceptions for the token vault. No Quarkus runtime dependency. |
| `ahem-vault-transit` | Optional HashiCorp Vault / OpenBao Transit key provider (included only when building with `-Pvault-transit`). |
| `ahem-server` | The Quarkus application: REST, scheduler, web UI and network adapters (`jjq`-based). |
| `ahem-mcp` | Standalone Quarkus MCP server (Streamable HTTP on `/mcp`) forwarding Bearer API keys to `ahem-server`. |
| `ahem-cli` | A Quarkus command-mode application. |

## Requirements

- JDK 25 (Temurin recommended)
- Nothing else: the Maven wrapper (`./mvnw`) downloads Maven

## Build and test

```shell
./mvnw -B verify
```

Locally the build rewrites sources into the project format (`formatter-maven-plugin` and `impsort-maven-plugin`, the same setup Quarkus core uses). When the `CI` environment variable is set, as on GitHub Actions, the same plugins fail the build if a source is not formatted.

## Code quality

[![Quality gate](https://sonarcloud.io/api/project_badges/measure?project=omatheusmesmo_ahem&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=omatheusmesmo_ahem)

The `unit-tests` job sends the sources and the coverage of the unit and `@QuarkusTest` classes to SonarQube Cloud. Its "Sonar way" quality gate looks at new code only: no new reliability, security or maintainability rating below A, at least 80 percent coverage, at most 3 percent duplicated lines and every security hotspot reviewed. The gate is informative: it is not a required check. Runs without the `SONAR_TOKEN` secret (pull requests from forks and from Dependabot) skip the analysis. The integration tests and the native executable are not measured.

`./mvnw -B verify -Pcoverage` writes the same coverage reports locally, to `target/site/jacoco-aggregate/index.html` of each module.

## Run the server

```shell
./mvnw quarkus:dev -pl ahem-server -am
```

The `-am` flag builds `ahem-api` from the reactor, so nothing needs to be installed first. Then:

```shell
curl http://localhost:8080/api/v1/info
curl http://localhost:9000/q/health
```

## Run the CLI

```shell
./mvnw package -pl ahem-cli -am
java -jar ahem-cli/target/quarkus-app/quarkus-run.jar
```

It prints the version and exits with code 0. `ahem skill install` writes the [agent skill](docs/content/docs/cli/index.md#agent-skill) that teaches an agent the publishing workflow.

## Native executable and container image

Ahem ships as a native executable. No local GraalVM is needed: the build runs inside the Mandrel builder image for JDK 25, so only Docker (or Podman) is required.

```shell
./mvnw verify -Dnative
```

That builds the native server and the native CLI and runs every integration test against them. To build the server image from source in one step:

```shell
docker build -t ahem:dev .
```

The server needs a PostgreSQL database, so the image is run with Docker Compose (next section) or with the `QUARKUS_DATASOURCE_JDBC_URL`, `QUARKUS_DATASOURCE_USERNAME` and `QUARKUS_DATASOURCE_PASSWORD` environment variables pointing at one. The schema is created and migrated at startup, optionally with a separate owner role (`AHEM_DB_MIGRATION_USER`, `AHEM_DB_MIGRATION_PASSWORD`; see [Database roles](docs/content/docs/self-hosting/database-roles.md)).

For an arm64 host such as the Orange Pi 5, build the image on a larger machine, never on the board (a native build needs several GB of memory):

```shell
docker buildx build --platform linux/arm64 -t ahem:dev-arm64 --load .
```

## Footprint

Ahem is sized for an Orange Pi 5 (`linux/arm64`, 8 GB RAM) running alongside other services, with a 512 MiB container limit for `ahem-server` and 512 MiB for PostgreSQL 18 (1 GiB total stack budget).

CI enforces these budgets on `ubuntu-24.04-arm` (`aarch64`) on every code change using [`scripts/footprint.sh`](scripts/footprint.sh) and uploads the measured `footprint-report` artifact:

| Measure | CI Budget (`ubuntu-24.04-arm`, `aarch64`) | Target hardware note |
| --- | --- | --- |
| Native container image (`ahem-server`) | <= 320 MiB | Native executable, the UBI 10 libraries it loads, AWT, FreeType and fonts |
| Process start to first ready answer of management `/q/health/ready` | <= 10 s | Includes Flyway migrations and bootstrap, not container creation |
| Idle resident memory (`ahem-server`, VmRSS) | <= 256 MiB | Container cap: 512 MiB (`-Xmx256m`) |
| Stack resident memory (`ahem-server` + PostgreSQL 18, including 300 MiB upload) | <= 1024 MiB | Upload temp files cleaned automatically |

To measure the published `linux/arm64` image directly on an Orange Pi 5 (requires only `docker`, `curl`, and POSIX `sh`):

```shell
scripts/footprint.sh ghcr.io/omatheusmesmo/ahem:dev
```

Set `AHEM_FOOTPRINT_UPLOAD_TEST=true` to include the 300 MiB streaming upload peak RSS and temporary file cleanup check, or set `AHEM_JVM_IMAGE=<image>` to add a side-by-side JVM comparison table.

## Run with Docker Compose

`deploy/compose.yaml` runs the native image and PostgreSQL 18, each limited to 512 MB.

```shell
cp deploy/.env.example deploy/.env
# edit deploy/.env: POSTGRES_PASSWORD, AHEM_SESSION_ENCRYPTION_KEY, AHEM_VAULT_KEYS_1, AHEM_BOOTSTRAP_API_KEY, AHEM_ADMIN_PASSWORD_HASH and AHEM_PUBLIC_MEDIA_SIGNING_KEY
docker compose -f deploy/compose.yaml up -d
curl -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" http://localhost:8080/api/v1/info
```

Every variable is described in [`deploy/.env.example`](deploy/.env.example). Upgrades, backups, CLI installation and platform terms reminders live in [`deploy/README.md`](deploy/README.md).

## Downloads

- **Server image**: `ghcr.io/omatheusmesmo/ahem`, `linux/amd64` and `linux/arm64`.
- **MCP server image**: `ghcr.io/omatheusmesmo/ahem-mcp`, same platforms. In Compose it starts with `--profile mcp`; see [Run the MCP server](docs/content/docs/self-hosting/index.md#run-the-mcp-server).
- **CLI**: native archives with SHA-256 checksums, from a release or from the rolling [`dev` pre-release](https://github.com/omatheusmesmo/ahem/releases/tag/dev) of `main`; see [Get the ahem CLI](docs/content/docs/self-hosting/index.md#get-the-ahem-cli).

Images are tagged `dev` on every push to `main` and with the version on a release. A release also attaches `ahem-mcp` binary archives.

## Access

The OAuth callback, signed public media URLs, the endpoints of the built-in OAuth server, and the sign-in and invitation pages are reachable without credentials ([tested list](e2e/anonymous-paths.tsv)). Everything else needs an API key or the web UI session. Health checks are served on a separate management port, bound to loopback.

- **API and MCP**: an API key sent as `Authorization: Bearer ahm_...`. The first one comes from `AHEM_BOOTSTRAP_API_KEY`; the others are created with `POST /api/v1/api-keys` (name and roles), listed with `GET` and revoked with `DELETE /api/v1/api-keys/{id}`. A key is shown once and stored only as a hash. `ahem-mcp` runs separately on port `8081` (`AHEM_MCP_HTTP_PORT`) pointing to `AHEM_MCP_SERVER_URL` (default `http://localhost:8080`) because `quarkus-mcp-server-http` requires `quarkus-jackson` while `ahem-server` uses `jjq-quarkus` (`quarkiverse/quarkus-mcp-server#1210`).

### MCP client configuration

The [MCP page](docs/content/docs/mcp/index.md) has the full setup, and `ahem mcp config` prints these.

If somebody invited you to their instance, follow [If you were invited](docs/content/docs/self-hosting/invited.md).

Claude Code (`claude mcp add`):

```shell
claude mcp add --transport http ahem http://localhost:8081/mcp --header "Authorization: Bearer ahm_..."
```

Generic Streamable HTTP MCP client:

```json
{
  "mcpServers": {
    "ahem": {
      "type": "http",
      "url": "http://localhost:8081/mcp",
      "headers": {
        "Authorization": "Bearer ahm_..."
      }
    }
  }
}
```
- **Users**: an administrator invites people by link; each gets a role ceiling (`reader`, `editor` or `approver`) and a second factor. Each user has their own content and social accounts. See [Users and invitations](docs/content/docs/self-hosting/users.md).
- **Roles**: `reader`, `editor`, `approver`, `admin`, each including the ones before it. Give an agent an `editor` key: it can draft and schedule, and only an `approver` can approve or publish. An approver can schedule and approve in one step (in the web UI, or explicitly with `--approve` / `"approve": true`; never over MCP).
- **OAuth clients**: the built-in authorization server at `/oauth/authorize` never preselects `approver`, requires a fresh web step-up for an `approver` grant when TOTP is enrolled, and names non-loopback redirect hosts. Turn public client registration off with `AHEM_OAUTH_SERVER_REGISTRATION_ENABLED=false`.
- **Retention**: a background job prunes old audit events (180 days by default), OAuth clients that never got a grant and expired OAuth rows, and removes media files after publishing; see [Retention and cleanup](docs/content/docs/self-hosting/index.md#retention-and-cleanup) (`AHEM_RETENTION_*`).
- **Web UI**: server-rendered Qute pages at `/ui/` (see [ADR 0003](docs/adr/0003-web-ui-qute.md)) for the admin user seeded from `AHEM_ADMIN_USERNAME` and `AHEM_ADMIN_PASSWORD_HASH` (Argon2id PHC hash, made with `ahem admin hash-password`) into `app_user` on first startup. New passwords have at least 20 characters (`AHEM_SECURITY_PASSWORD_MIN_LENGTH`). Two-factor authentication (TOTP, RFC 6238, with SHA-256: the authenticator app has to support it) is required by default (`AHEM_SECURITY_TOTP_REQUIRED=true`), with 10 single-use recovery codes, an authenticator replacement flow from `/ui/security` that needs a fresh step-up and keeps the current authenticator active until the new one is confirmed (a confirmed enrolment or replacement signs out the other sessions), lockout after repeated failures, step-up verification for sensitive actions (`X-Ahem-Totp` header on REST when TOTP is enrolled), "Sign out everywhere" session revocation, a list of web sessions with individual revocation (`/ui/security`, `ahem sessions`), passkeys registered on `/ui/security` that sign-in and web step-up accept in place of a code, with an opt-in passkey only setting per user that refuses authenticator codes, and an append-only audit log (`/ui/audit`, `GET /api/v1/admin/audit`, `ahem audit`). Secrets can also be supplied via `AHEM_*_FILE` environment variables (Docker secrets).
- **Lock down**: if a session, key or agent may be compromised, `ahem lockdown` (or the button on `/ui/security`, or `POST /api/v1/admin/lockdown`) pauses publishing and revokes every web session and OAuth grant, and optionally the other API keys. Only the web UI lifts it. See [If you think you were compromised](docs/content/docs/self-hosting/compromised.md).
- **Local TOTP reset**: TOTP reset is intentionally never exposed over HTTP. If you lose both your authenticator device and recovery codes, reset TOTP locally via PostgreSQL (replace `admin` with the user name) and re-enrol on next sign-in. The statement also turns [passkey only](docs/content/docs/self-hosting/passkeys.md) off, which would otherwise refuse the codes of the new authenticator:

```shell
docker compose -f deploy/compose.yaml exec postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -c "update app_user set totp_enabled = false, totp_secret_enc = null, totp_secret_nonce = null, totp_key_version = null, totp_last_step = null, passkey_only = false, session_version = session_version + 1 where username = 'admin';"
```
- **Tokens at rest**: the OAuth tokens of the connected accounts and admin TOTP secrets are encrypted through the pluggable `KeyProvider` (`AHEM_VAULT_PROVIDER`, default `config` using AES-256-GCM under `AHEM_VAULT_KEYS_<version>`). To rotate keys, add the next version, set `AHEM_VAULT_ACTIVE_KEY_VERSION`, restart and call `POST /api/v1/admin/vault/rotate`. For optional external key custody with HashiCorp Vault or OpenBao Transit, build with `-Pvault-transit`, set `AHEM_VAULT_PROVIDER=vault-transit` with `AHEM_VAULT_TRANSIT_*`, and migrate existing rows resumable and idempotently with `POST /api/v1/admin/vault/migrate` (see [Vault Transit](docs/content/docs/self-hosting/vault-transit.md)). Back the active key up: without it every account has to be connected again.
- **Connected accounts**: set `AHEM_PUBLIC_BASE_URL` and per-network client credentials (`AHEM_NETWORKS_<NETWORK>_ENABLED`, `_CLIENT_ID`, `_CLIENT_SECRET`). Start an authorization flow with `POST /api/v1/accounts/connect/{network}`, inspect accounts and token health with `GET /api/v1/accounts` and `GET /api/v1/accounts/health`, and disconnect with `DELETE /api/v1/accounts/{id}` (Google tokens are revoked on disconnect and stored YouTube data is purged immediately). Reel defaults can be adjusted with `AHEM_NETWORKS_INSTAGRAM_SHARE_TO_FEED` (`true`), `AHEM_NETWORKS_INSTAGRAM_REEL_THUMB_OFFSET_MS` (`0`, used without a cover), and `AHEM_NETWORKS_INSTAGRAM_REEL_POLL_INTERVAL` (`1m`, at most one minute). YouTube defaults can be adjusted with `AHEM_NETWORKS_YOUTUBE_CATEGORY_ID` (`28`), `AHEM_NETWORKS_YOUTUBE_UPLOAD_AHEAD` (`false`), and `AHEM_NETWORKS_YOUTUBE_DAILY_CAP` (`5` uploads/channel/day). Note: Google may curtail or disable a YouTube API project after 90 consecutive days of inactivity.
- **Media library**: upload files via multipart `POST /api/v1/media` (stored content-addressed under `AHEM_MEDIA_ROOT`, deduplicated by SHA-256 for each user), look up by hash with `GET /api/v1/media?sha256=`, stream bytes (a single satisfiable HTTP `Range` gets a 206, anything else the whole file) from `GET /api/v1/media/{id}/content`, and remove unused assets with `DELETE /api/v1/media/{id}`. Prepare a cached Instagram JPEG with `POST /api/v1/media/{id}/variants/jpeg`; transparent pixels use `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` (default white) and encoding uses `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` (default 0.92). Reel cover JPEGs are prepared automatically.
- **Public media**: Instagram fetches images and Reel videos from `GET /public/media/{token}/{filename}`. Tokens use `AHEM_PUBLIC_MEDIA_SIGNING_KEY` and work only while the publication is publishing. The configured `AHEM_PUBLIC_MEDIA_TTL` defaults to 15 minutes; Reel video and cover links use a 25-hour lifetime for Meta's processing. See [Public access](docs/content/docs/self-hosting/public-access.md).
- **Manual tasks and agenda**: human follow-up steps and `NEEDS_ATTENTION` failures are exposed at `GET /api/v1/tasks`, `POST /api/v1/tasks/{id}/complete` and `POST /api/v1/tasks/{id}/dismiss` (CLI: `ahem tasks list|done|dismiss`). Series agendas are rendered as JSON or Markdown (`Accept: text/markdown`) at `GET /api/v1/series/{slug}/agenda?lang=pt|en` with default language `AHEM_AGENDA_DEFAULT_LANG` (`pt`) (CLI: `ahem agenda <series> [--markdown] [--lang pt|en] [--out <file>]`).
- **Errors**: every error is `application/problem+json` (RFC 9457). The OpenAPI document is at `/q/openapi` and needs a key.
- **Health and observability**: readiness (`/q/health/ready`) is served on the management interface (port 9000, bound to loopback in the container and never published) and checks PostgreSQL, writable `AHEM_MEDIA_ROOT`, active vault key presence, time zone data, and public media gateway readiness. Liveness (`/q/health/live`) verifies the dispatcher poll heartbeat. Informational health groups expose accounts needing re-authorization or close to expiry (`/q/health/group/accounts`) and per-network circuit breaker states (`/q/health/group/networks`) without failing readiness. Production emits structured JSON logs (dev uses human-readable format); every HTTP request has an id that is returned in `X-Request-Id` and is on its log lines. See [Logs and troubleshooting](docs/content/docs/self-hosting/logging.md). Every publication step and every call to a network is one event with the publication id, without tokens, addresses or bodies. Optional HMAC-SHA256 signed webhooks notify on `PUBLISHED`, `FAILED`, and `NEEDS_ATTENTION` via `AHEM_NOTIFY_WEBHOOK_URL` and `AHEM_NOTIFY_WEBHOOK_SECRET`, and send [security alerts](docs/content/docs/self-hosting/security-alerts.md) for audit events. Every audit event is also a log line in the `ahem.audit` category. Micrometer/Prometheus is intentionally omitted to stay comfortably within the 512 MB container budget on arm64 hardware.
- **Metrics**: scheduled collection runs at `AHEM_METRICS_COLLECT_AFTER` (default `48h`) and optional `AHEM_METRICS_EXTRA_CHECKPOINTS` (default `24h,7d`), polling every `AHEM_METRICS_POLL_INTERVAL` (default `15m`). X metrics reads use `AHEM_NETWORKS_X_PRICE_READ` (default `0.005` USD per tweet) inside the monthly budget guardrail. Instagram insights request configurable metric lists via `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_CAROUSEL_METRICS` and `AHEM_NETWORKS_INSTAGRAM_INSIGHTS_REEL_METRICS`, map `views` to `impressions`, and retry once if Meta rejects a retired metric name. YouTube Analytics is opt-in via `AHEM_NETWORKS_YOUTUBE_ANALYTICS_ENABLED` (`false`), and retained YouTube API snapshots are reconfirmed every `AHEM_METRICS_RECONFIRMATION_INTERVAL` (default `24h`) under the 30-day policy. LinkedIn analytics are opt-in through `AHEM_NETWORKS_LINKEDIN_SCOPES` (`r_member_postAnalytics`) and separate Community Management API credentials (`AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_ID`, `AHEM_NETWORKS_LINKEDIN_ANALYTICS_CLIENT_SECRET`); without them, Ahem opens an "Enter LinkedIn numbers" manual task at the 48-hour checkpoint and closes it automatically once manual or collected metrics are saved. Endpoints: `GET /api/v1/publications/{id}/metrics`, `POST /api/v1/publications/{id}/metrics/collect`, `PUT /api/v1/publications/{id}/metrics/manual`, `GET /api/v1/series/{slug}/metrics`, `GET /api/v1/series/{slug}/metrics.csv`, and `GET /api/v1/series/{slug}/metrics/compare?by=linkedin_format`. CLI: `ahem metrics show`, `ahem metrics csv [--out <file>]`, `ahem metrics collect`, and `ahem metrics set`. Derived per-1,000 metrics (such as `saves_per_1000`) are explicitly disclosed as Ahem-computed values rather than native platform metrics. Disconnecting an account purges API-collected and unavailable snapshots while leaving `MANUAL` entries untouched.

## Documentation

The documentation is a [Roq](https://iamroq.dev/) static site in [`docs/`](docs/). Its sections:

- [Getting started](docs/content/docs/getting-started/index.md)
- [Self-hosting](docs/content/docs/self-hosting/index.md)
  - [Network isolation](docs/content/docs/self-hosting/network-isolation.md): internal database network, outbound destinations and LAN blocking rules
  - [If you think you were compromised](docs/content/docs/self-hosting/compromised.md)
  - [Hardened deployment](docs/content/docs/self-hosting/hardened-deployment.md): Cloudflare Tunnel and Access, with no host port
- [Networks](docs/content/docs/networks/index.md)
- [Kit format](docs/content/docs/kit-format/index.md)
- [CLI](docs/content/docs/cli/index.md)
- [MCP](docs/content/docs/mcp/index.md)
- [Architecture](docs/content/docs/architecture/index.md)

Preview it locally with `./mvnw quarkus:dev` inside `docs/`, then open http://localhost:8080.

## Contributing

Read [AGENTS.md](AGENTS.md) first: it holds the workflow, architecture, native image and testing rules for humans and coding agents alike.

Found a security issue? Report it privately, never in a public issue: see [SECURITY.md](SECURITY.md).

## Licence

Ahem is licensed under the GNU Affero General Public License v3.0. See [LICENSE](LICENSE).
