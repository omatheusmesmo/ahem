---
title: Hardening
description: What the container stack locks down, what an attacker who controls the server process can still reach, the trade-offs, and what changes for an existing installation.
---

`deploy/compose.yaml` assumes that the server process could one day be taken over, and limits what that process can do. This page says what the limits are, where they stop and what they cost.

## TL;DR

1. Use `deploy/compose.yaml` as it is: it applies the [container limits](#what-the-stack-locks-down).
2. [Block your home network](#block-the-local-network) with firewall rules on the host.
3. To debug, run `docker compose logs ahem`: the server image has no shell.
4. [Verify the images](#verify-the-images) before you pin them.
5. On an existing installation, back up and then follow [Upgrade an existing installation](#upgrade-an-existing-installation).

## What the stack locks down

| Measure | `ahem` | `postgres` |
| --- | --- | --- |
| Image without a shell, coreutils or a package manager | yes | no (official image) |
| Runs as an unprivileged user | uid 1001 | uid 999 (`user: postgres`) |
| Read-only root filesystem | yes, `/data` and `/tmp` are writable | yes, its volume, `/tmp` and `/var/run/postgresql` are writable |
| Linux capabilities | all dropped | all dropped |
| `no-new-privileges`, process and memory limits | yes | yes |
| Network | outbound network and the internal one | internal network only |

The `database-role` service, which runs for a few seconds before each start of the server, has the limits of `postgres` with 64 MB of memory and only the internal network.

The `ahem-mcp` image is built the same way as the server image and has the same container limits.

The server image holds the executable, the libraries it loads (from Red Hat UBI 10), the fonts for image conversion, CA certificates, two accounts and a health check program. It keeps the list of the RPM packages those files come from, so image scanners still report vulnerabilities in them.

## What an attacker who controls the process can reach

Whoever runs code inside the server process has what the server has:

- every secret in its environment or mounted files: the vault keys, the session key, the media signing key, the network client secrets and the database passwords. With [two database roles](/docs/self-hosting/database-roles/), that includes the owner password, which the server needs for migrations;
- therefore the OAuth tokens of the connected accounts, which the vault keys decrypt, and all content and media;
- the database, over the internal network;
- the internet, because publishing needs it, and your home network and the host unless you [block the local network](/docs/self-hosting/network-isolation/#block-the-home-network) with a firewall on the host.

What the measures above take away:

- no shell or ready-made tool to run, and no package manager to install one;
- no change to the program, the libraries or the rest of the image, so a restart returns to the published code;
- no capability and no way to gain one through a setuid program;
- no route to PostgreSQL for other containers on the host, and no route out of the database.

They are not a sandbox. The `/data` volume must be writable and allows execution, so an attacker can put their own static binary there and run it. Treat the secrets as exposed after a compromise and follow [If you think you were compromised](/docs/self-hosting/compromised/).

## Block the local network

Compose cannot filter by destination. The rules that keep the server away from private addresses (RFC 1918) while it keeps outbound HTTPS are on the [Network isolation](/docs/self-hosting/network-isolation/) page. Apply them on the host.

## Rootless Docker or Podman

A rootless engine means that escaping the container lands in an unprivileged account. See [Docker socket and rootless engines](/docs/self-hosting/network-isolation/#docker-socket-and-rootless-engines) for what changes, in particular that the firewall rules of that page do not apply.

## Trade-offs

- **No shell to debug with.** `docker compose exec ahem sh` fails. Read `docker compose logs ahem`, run `docker compose exec ahem /work/healthcheck --print` for the readiness report, or attach a second container to the same network:

  ```shell
  docker run --rm -it --network "container:$(docker compose -f deploy/compose.yaml ps -q ahem)" alpine
  ```

- **Read-only root filesystem.** A path you configure outside `/data` (`AHEM_MEDIA_ROOT`, `AHEM_MEDIA_UPLOADS_DIR`, `AHEM_KITS_ROOT`) needs its own volume, writable by uid 1001.
- **`/tmp` in memory.** It is limited to 64 MB, counts towards the memory limit and is empty after a restart. Uploads do not use it: they are written below `/data`.
- **PostgreSQL without root.** The image entry point can no longer repair the ownership of files. Bind mounts and mounted secret or certificate files must be readable by uid 999.
- **Pinned PostgreSQL image.** `compose.yaml` names a digest, so `docker compose pull` does not fetch a newer minor release by itself. Take the digest from a newer `compose.yaml` of the project.
- **Ahem images by tag.** They are not pinned by digest yet. To pin one, set `AHEM_IMAGE=ghcr.io/omatheusmesmo/ahem:<version>@sha256:<digest>` in `deploy/.env` and verify it as described in [Verify the images](#verify-the-images).

## Verify the images

`docker buildx imagetools inspect ghcr.io/omatheusmesmo/ahem:<version>` prints the digest of a tag. The published images are signed with cosign by the publish workflow of the repository; verify them with cosign 3 or later.

## Upgrade an existing installation

1. Back up the database, the media volume and `deploy/.env`.
2. Take the new `deploy/compose.yaml` together with the new image. If you copied settings into your own Compose file, add `read_only`, `tmpfs` and `cap_drop` to `ahem`, and `user: postgres` with the same options and the `/var/run/postgresql` tmpfs to `postgres`.
3. The health check is now `/work/healthcheck`. Change monitoring jobs or override files that call `/work/healthcheck.sh`.
4. Replace commands that run `bash` or `sh` inside the `ahem` or `ahem-mcp` containers.
5. If PostgreSQL uses a bind mount instead of the `ahem-postgres` volume, make sure uid 999 owns it (`sudo chown -R 999:999 <directory>`). The named volume of the stack already has that owner.
6. Start the stack: `docker compose -f deploy/compose.yaml up -d`.
