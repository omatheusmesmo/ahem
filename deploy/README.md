# Deploying Ahem

This directory runs Ahem and PostgreSQL 18 with Docker Compose, sized for a single-board computer such as an Orange Pi 5 (8 GB RAM shared with other services). Each container is capped at 512 MB.

## Quick start

On Linux, one command installs the stack into `~/ahem`, asks for the administrator password and generates the other secrets. Read [`install.sh`](install.sh) before you pipe it into a shell; [One-command install](../docs/content/docs/self-hosting/index.md#one-command-install) describes it.

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash
```

From a checkout, the same by hand:

```shell
cp deploy/.env.example deploy/.env
# Edit deploy/.env and set the required secrets (see comments inside .env.example).
docker compose -f deploy/compose.yaml up -d
```

`deploy/compose.yaml` and `deploy/.env.example` name the release `0.1.1`, as the multi-arch images `ghcr.io/omatheusmesmo/ahem:0.1.1` and `ghcr.io/omatheusmesmo/ahem-mcp:0.1.1`. Set `AHEM_IMAGE` (and `AHEM_MCP_IMAGE`) in `deploy/.env` to run another release or a locally built image. The tag `dev` is the rolling build of `main`, rebuilt on every push; after setting it, `docker compose pull` updates it.

Releases follow the Quarkus-style prepare/perform workflow (without JReleaser):

1. Open and merge a PR updating `release.current-version` and `release.next-version` in `.github/project.yml`.
2. `.github/workflows/release-prepare.yml` bumps POMs, creates and pushes the annotated `v<version>` tag, triggers `.github/workflows/release-perform.yml` and pushes the branch `chore/release-<version>-next-version`. It never pushes `main`.
3. Open the pull request of that branch with the command in the workflow run summary and merge it when green. It moves `main` to `next-version`.
4. `release-perform.yml` calls `.github/workflows/publish-images.yml` and `.github/workflows/publish-mcp-image.yml` (both also triggered directly on every push to `main` for the `:dev` tag), builds native CLI and MCP archives with SHA-256 checksums, generates the CycloneDX SBOMs, attests provenance, and publishes the GitHub Release.

The release notes are `docs/release-notes/<version>.md`, when the tagged commit has that file, followed by the list of conventional commits. Write it and merge it before step 1. Without it the notes are the commit list alone.

The pull request of step 1 must come from a branch of this repository: a run for a pull request from a fork has a read-only token and cannot push the tag.

To try the preparation without publishing, run the `Prepare Release` workflow by hand with the two versions: it pushes and triggers nothing.

### Versions of a release

The examples are those of `0.1.0`, the first release. The pull request of step 1 sets, in `.github/project.yml`:

```yaml
release:
  current-version: 0.1.0
  next-version: 0.2.0-SNAPSHOT
```

`current-version` is written without a `v`, and a `-SNAPSHOT` value releases nothing. `next-version` is your choice (`0.1.1-SNAPSHOT` for a patch line); `-SNAPSHOT` is added when it is missing. A dry run of `Prepare Release` takes the same two values as its `release-version` and `next-version` inputs. A manual `Perform Release` takes `tag` (`v0.1.0`) and `dry_run`, which is `true` unless you clear it.

The release commit sets every POM of the reactor to `0.1.0`, so these agree:

| Where | What it says |
|---|---|
| Git tag and GitHub Release | `v0.1.0`, "Ahem 0.1.0" |
| `GET /api/v1/info` and the web UI footer | `0.1.0` |
| `ahem --version` | `0.1.0` |
| `ahem-mcp`, in the server information of MCP | `0.1.0` |
| `ghcr.io/omatheusmesmo/ahem` and `ahem-mcp` | tags `0.1.0`, `0.1` and `latest` |
| Archives | `ahem-cli-0.1.0-linux-<arch>.tar.gz`, `ahem-mcp-0.1.0-linux-<arch>.tar.gz` |

`deploy/compose.yaml`, `deploy/.env.example`, the README files and the docs name a release in image tags and install commands. After a later release is published, move them to it; `git grep -n -F '0.1.1'` finds the places that name the current one.

### What may be published

Every publishing workflow first runs `.github/scripts/require-reviewed-commit.sh`, taken from `main`, and stops when it refuses:

| Published | Allowed commit |
|---|---|
| `dev` images and CLI archives | Any commit reachable from `main`. |
| A release `X.Y.Z` | The commit of tag `vX.Y.Z`, with one parent that is on `main` and no change but the `<version>` of `pom.xml` files. |

The run itself must be on `main` or on a `v*` tag, and no other version name (such as `latest`) can be pushed. So `Publish images` and `Publish MCP image` can still be run by hand with `push` set, to rebuild `dev` from `main` or to republish a tagged release, for example `gh workflow run publish-images.yml --ref v0.1.0 -f version=0.1.0 -f ref=v0.1.0 -f push=true`. Runs that push nothing may build any ref.

The check lives in the workflow files, and GitHub runs the workflow file of the branch or tag that triggered the run. It stops mistakes and unreviewed refs, not someone with write access who edits a workflow on a branch. Such an image is signed with that branch or tag in its certificate, so verify the signature as described in [Self-hosting](../docs/content/docs/self-hosting/index.md) before deploying.

### Protection of `main`

`.github/rulesets/main.json` is the rule of `main`: a pull request, the `verify` and `native` checks, no force push, no deletion and no bypass actor. Nothing applies the file automatically. A repository administrator replaces the live ruleset with it:

```shell
id=$(gh api repos/omatheusmesmo/ahem/rulesets --jq '.[] | select(.name | startswith("main:")) | .id')
gh api -X PUT "repos/omatheusmesmo/ahem/rulesets/$id" --input .github/rulesets/main.json
gh api repos/omatheusmesmo/ahem/rules/branches/main --jq '[.[].type]'
```

When a broken check blocks its own fix, an administrator sets the ruleset to "Disabled" under Settings, Rules, merges the fix and sets it back to "Active".

### Protection of release tags

`.github/rulesets/release-tags.json` forbids moving and deleting `v*` tags, for everyone. A repository administrator creates it once:

```shell
gh api -X POST repos/omatheusmesmo/ahem/rulesets --input .github/rulesets/release-tags.json
```

A later change to the file replaces the live ruleset with `gh api -X PUT "repos/omatheusmesmo/ahem/rulesets/$id"`, where `$id` comes from `gh api repos/omatheusmesmo/ahem/rulesets`. Creating a `v*` tag stays possible for anyone with write access: the release workflow creates it with the workflow token, which a ruleset of a user-owned repository cannot exempt. A tag that the release preparation did not produce publishes nothing. To remove a tag left behind by a failed release, set the ruleset to "Disabled", delete the tag and set it back to "Active".

To build from source instead (never run a native build on the Orange Pi itself):

```shell
docker build -t ahem:dev .
# Set AHEM_IMAGE=ahem:dev in deploy/.env, then:
docker compose -f deploy/compose.yaml up -d
```

Verify readiness and version metadata:

```shell
docker compose -f deploy/compose.yaml exec ahem /work/healthcheck && echo ready
curl -H "Authorization: Bearer $AHEM_BOOTSTRAP_API_KEY" http://127.0.0.1:8080/api/v1/info
```

## Networks

PostgreSQL is on an internal network with no route out. Only `ahem` also joins a network with a way out. See [Network isolation](../docs/content/docs/self-hosting/network-isolation.md) for the outbound destinations and the firewall rules that keep the server off your home network.

## MCP server

The `ahem-mcp` service starts only with the `mcp` profile and publishes no port unless you add `deploy/compose.mcp-port.yaml`:

```shell
docker compose -f deploy/compose.yaml -f deploy/compose.mcp-port.yaml --profile mcp up -d
```

See [Run the MCP server](../docs/content/docs/self-hosting/index.md#run-the-mcp-server).

## Database roles

The server connects as `AHEM_DB_RUNTIME_USER`, a role that cannot run DDL or rewrite the audit log and that row level security applies to; `POSTGRES_USER` runs the migrations. The `database-role` service creates the role with `postgres/10-runtime-role.sh` before the server starts. A new installation needs `AHEM_DB_RUNTIME_PASSWORD` in `.env`. An installation from before this keeps starting with one role until you set both values. See [Database roles](../docs/content/docs/self-hosting/database-roles.md).

## Upgrading

1. Back up the database, media volume and `deploy/.env` (see below).
2. Update `AHEM_IMAGE` in `deploy/.env` to the new release tag.
3. Coming from a stack without the `backend` network, run `docker compose -f deploy/compose.yaml down` once (without `-v`, which deletes the data).
4. Coming from an image with a shell, take the new `compose.yaml` and read [the upgrade steps of the Hardening page](../docs/content/docs/self-hosting/hardening.md#upgrade-an-existing-installation).
5. Pull and restart:

```shell
docker compose -f deploy/compose.yaml pull
docker compose -f deploy/compose.yaml up -d
```

Flyway applies pending database migrations automatically when the server starts. If a release fails to start after a migration, restore the previous image tag and the database dump taken before upgrading.

## Backup and restore

A complete backup needs three pieces:

1. **PostgreSQL database** (`ahem-postgres` volume):

```shell
docker compose -f deploy/compose.yaml exec -T postgres \
  pg_dump -U "${POSTGRES_USER:-ahem}" -Fc "${POSTGRES_DB:-ahem}" > "ahem-db-$(date -u +%Y%m%dT%H%M%SZ).dump"
```

2. **Media volume** (`ahem-data`, mounted at `/data`):

```shell
docker run --rm \
  -v ahem_ahem-data:/data:ro \
  -v "$(pwd)":/backup \
  alpine tar -czf "/backup/ahem-media-$(date -u +%Y%m%dT%H%M%SZ).tar.gz" -C /data .
```

3. **Environment secrets and vault key** (`deploy/.env`):

Store an encrypted copy of `deploy/.env` outside the host, especially:

- `AHEM_VAULT_KEYS_*` and `AHEM_VAULT_ACTIVE_KEY_VERSION` (losing the active vault key makes stored OAuth tokens unreadable and forces reconnecting every account)
- `AHEM_SESSION_ENCRYPTION_KEY`
- `AHEM_PUBLIC_MEDIA_SIGNING_KEY`
- `POSTGRES_PASSWORD`
- `AHEM_DB_RUNTIME_PASSWORD`

To restore PostgreSQL from a dump into a fresh instance:

```shell
docker compose -f deploy/compose.yaml up -d postgres
docker compose -f deploy/compose.yaml exec -T postgres \
  pg_restore -U "${POSTGRES_USER:-ahem}" -d "${POSTGRES_DB:-ahem}" --clean --if-exists < ahem-db.dump
docker compose -f deploy/compose.yaml up -d ahem
```

## Installing the CLI

Use the installer script, which downloads the release archive for your Linux architecture (`amd64` or `arm64`) and verifies its SHA-256 checksum before installing:

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install-cli.sh | bash -s -- 0.1.1
```

Without a version the script installs the latest release. To choose the version and the directory from a checkout:

```shell
AHEM_VERSION=0.1.1 INSTALL_DIR=/usr/local/bin bash deploy/install-cli.sh
```

To install the development build of `main` (the rolling `dev` pre-release):

```shell
bash deploy/install-cli.sh dev
```

After installation, check the version, commit, source URL and licence:

```shell
ahem version --verbose
```

## Licence and source code

Ahem is licensed under `AGPL-3.0-only`. The corresponding source URL is exposed in:

- `GET /api/v1/info` (`sourceUrl` and `commit`)
- The web UI footer (both authenticated shell and sign-in page)
- `ahem version --verbose` (`sourceUrl`, `commit` and `license`)

Dependency licences are shipped inside the server container at `/work/THIRD-PARTY.txt`. The repository licence is at `/work/LICENSE` (when built from the root `Dockerfile`) and in the CLI release archive. The MCP image and archive carry their dependency licences in `THIRD-PARTY.txt`.

## Platform terms and operational checklist

These operational reminders come from [`docs/adr/0002-platform-terms.md`](../docs/adr/0002-platform-terms.md):

- **Before cutting a release tag**: check every official policy URL listed in `docs/adr/0002-platform-terms.md`. Re-read any document whose `Last updated` or `Last revised` date changed since `2026-12-17` (and check undated pages quarterly). Update the ADR and affected guardrails if terms changed.
- **LinkedIn security incidents**: report any security incident affecting LinkedIn data within **24 hours** to `security@linkedin.com` (LinkedIn API Terms Sec 7.1.d).
- **Meta (Instagram) 28-day inactivity**: Meta Platform Terms Sec 7.e.iii allows Meta to suspend or revoke unused permissions or APIs after **28 days** of inactivity. Check account health and permissions before scheduling after an idle period.
- **YouTube 90-day inactivity**: YouTube Developer Policies Sec III.D.4 notes that an API project inactive for **90 consecutive days** may have its quota or credentials disabled or curtailed. Keep auth/video reconfirmation within 30 days as well (Sec III.E.4).
