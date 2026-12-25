<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/public/images/ahem-logo-dark.svg">
    <img src="docs/public/images/ahem-logo.svg" alt="Ahem" height="56">
  </picture>
</h1>

[![Quality gate](https://sonarcloud.io/api/project_badges/measure?project=omatheusmesmo_ahem&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=omatheusmesmo_ahem)

Ahem is a self-hosted social publishing service for your own accounts, built for both humans and agents. One core, four front doors: a web UI and a CLI for drafting, scheduling, reviewing and publishing directly, plus a REST API and an MCP server so agents can draft and schedule while humans keep final approval. It targets Quarkus 4 and Java 25, and is built to run as a GraalVM (Mandrel) native executable in a small container on `linux/arm64` (a home lab Orange Pi 5 with 8 GB of RAM is the reference) and `linux/amd64`.

## What you get

- A web UI and a CLI to draft, schedule, review and publish, a REST API, and an MCP server for agents.
- Human approval before anything goes out. Give an agent an `editor` key: it can draft and schedule, and only an `approver` can approve or publish.
- Several users, each with their own content and social accounts, a second factor (TOTP and passkeys), an audit log and security alerts.
- Tokens of connected accounts encrypted at rest.

## Quick start

`deploy/compose.yaml` runs the native image and PostgreSQL 18, each limited to 512 MB. On Linux one command installs it into `~/ahem` (read [the script](deploy/install.sh) first; [what it does](docs/content/docs/self-hosting/index.md#one-command-install)):

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash
```

It runs the release `0.1.0`.

From a checkout, by hand:

```shell
cp deploy/.env.example deploy/.env
# edit deploy/.env: POSTGRES_PASSWORD, AHEM_DB_RUNTIME_PASSWORD, AHEM_SESSION_ENCRYPTION_KEY, AHEM_VAULT_KEYS_1, AHEM_BOOTSTRAP_API_KEY, AHEM_ADMIN_PASSWORD_HASH and AHEM_PUBLIC_MEDIA_SIGNING_KEY
docker compose -f deploy/compose.yaml up -d
curl -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" http://localhost:8080/api/v1/info
```

Every variable is described in [`deploy/.env.example`](deploy/.env.example). Upgrades, backups, CLI installation and platform terms reminders live in [`deploy/README.md`](deploy/README.md).

## Downloads

- **Server image**: `ghcr.io/omatheusmesmo/ahem`, `linux/amd64` and `linux/arm64`.
- **MCP server image**: `ghcr.io/omatheusmesmo/ahem-mcp`, same platforms. In Compose it starts with `--profile mcp`; see [Run the MCP server](docs/content/docs/self-hosting/index.md#run-the-mcp-server).
- **CLI**: native archives with SHA-256 checksums. `curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install-cli.sh | bash -s -- 0.1.0` installs the release; the rolling [`dev` pre-release](https://github.com/omatheusmesmo/ahem/releases/tag/dev) follows `main`. See [Get the ahem CLI](docs/content/docs/self-hosting/index.md#get-the-ahem-cli).

Images are tagged with the version on a release, such as `0.1.0`, and `dev` on every push to `main`. A release also attaches `ahem-mcp` binary archives.

## Documentation

The documentation is a [Roq](https://iamroq.dev/) static site in [`docs/`](docs/):

- [Getting started](docs/content/docs/getting-started/index.md)
- [Self-hosting](docs/content/docs/self-hosting/index.md): install, upgrade, back up, secure, and the [footprint budgets](docs/content/docs/self-hosting/index.md#footprint)
  - [If you were invited](docs/content/docs/self-hosting/invited.md)
  - [Hardened deployment](docs/content/docs/self-hosting/hardened-deployment.md): Cloudflare Tunnel and Access, with no host port
  - [If you think you were compromised](docs/content/docs/self-hosting/compromised.md)
- [Configuration reference](docs/content/docs/configuration/index.md)
- [Networks](docs/content/docs/networks/index.md)
- [Web UI](docs/content/docs/web-ui/index.md)
- [CLI](docs/content/docs/cli/index.md) and [MCP](docs/content/docs/mcp/index.md)
- [REST API](docs/content/docs/rest-api/index.md)
- [Kit format](docs/content/docs/kit-format/index.md)
- [Architecture](docs/content/docs/architecture/index.md) and [decision records](docs/adr/)

Preview it locally with `./mvnw quarkus:dev` inside `docs/`, then open http://localhost:8080.

## Build from source

You need JDK 25, and Docker or Podman for the native executables. The Maven wrapper downloads Maven.

```shell
./mvnw -B verify
./mvnw quarkus:dev -pl ahem-server -am
```

The code is four modules (`ahem-core`, `ahem-server`, `ahem-cli`, `ahem-mcp`). Native builds, image builds and the other commands are in [AGENTS.md](AGENTS.md#commands).

## Contributing

Read [AGENTS.md](AGENTS.md) first: it holds the workflow, architecture, native image and testing rules for humans and coding agents alike.

Found a security issue? Report it privately, never in a public issue: see [SECURITY.md](SECURITY.md).

## Licence

Ahem is licensed under the GNU Affero General Public License v3.0. See [LICENSE](LICENSE).
