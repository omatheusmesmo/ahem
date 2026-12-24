---
title: Small cloud instance
description: Running Ahem on a small arm64 virtual machine with one data volume.
---

Ahem runs on a small `linux/arm64` virtual machine the same way it runs on a board at home. Follow
[Self-hosting](/docs/self-hosting/) and use the published images. Do not build the native image on the
instance. This page lists what is different in the cloud.

## TL;DR

1. To keep the data on its own disk, point Docker's data directory at it before the first start.
2. Follow [Self-hosting](/docs/self-hosting/) with the published images. Do not build on the instance.
3. Keep `AHEM_HTTP_BIND=127.0.0.1` and open no inbound port for Ahem.
4. Reach the web UI through a tunnel, a VPN or SSH port forwarding.
5. Back up away from the instance, and keep the vault keys somewhere else.
6. Set a budget alert at your provider.

## One volume for the database and the media

`deploy/compose.yaml` keeps the database in the named volume `ahem-postgres` and the media in the named
volume `ahem-data`. Docker keeps both in its data directory. To keep both on one separate disk, attach
the disk, mount it, and point Docker's data directory to it **before the first start**, in
`/etc/docker/daemon.json`:

```json
{
  "data-root": "/mnt/ahem/docker"
}
```

Restart Docker afterwards. Make sure the disk is mounted at boot, before Docker starts. Otherwise Docker
starts with an empty directory. If you already have data, move it with Docker stopped, or restore it from
a backup.

Media stays on the disk, so watch the free space.

## Memory

Compose limits `ahem` and `postgres` to 512 MB each. The optional MCP server and tunnel connector have
128 MB each. Choose an instance with more memory than the limits of the services you run, so that the
operating system has room. Keep `AHEM_MAX_HEAP` well below the limit of the `ahem` container.

## Backups

A cloud disk can be lost or deleted like any other. Follow
[Backups and restore](/docs/self-hosting/#backups-and-restore) and keep a copy away from the instance and
the account that runs it. A disk snapshot is useful, but take the database dump too. Keep the vault keys
somewhere else: a backup without them cannot be used to read the account tokens.

## No open ports

Keep `AHEM_HTTP_BIND=127.0.0.1` and open no inbound port for Ahem in the firewall of the provider.
Reach the web UI in one of these ways:

- **A tunnel** from the instance to a public `https` address. See
  [Public access](/docs/self-hosting/public-access/#cloudflare-tunnel) and
  [Hardened deployment](/docs/self-hosting/hardened-deployment/).
- **A private network** such as a VPN, or SSH port forwarding, to the port on the instance.

Connecting a network needs your browser to reach the address in `AHEM_PUBLIC_BASE_URL` for the callback.
Instagram also downloads your media from `AHEM_PUBLIC_MEDIA_BASE_URL` (unset, the same address), so it needs a
public `https` address there. A public address has to expose only `/oauth/callback/` and `/public/media/`. See [Public access](/docs/self-hosting/public-access/).

Cloud instances often have a metadata service on the local network. The rules in
[Network isolation](/docs/self-hosting/network-isolation/) limit what the server can reach.

## Cost alerts

Set a budget alert in the billing page of your provider. An alert only warns you: it does not stop the
instance or the charges, and Ahem keeps publishing. That is usually what you want, because a hard stop
can also lose a scheduled post.

The X API is paid per use and is billed by X, not by your cloud provider.
`AHEM_NETWORKS_X_MONTHLY_BUDGET` sets a limit inside Ahem, see the
[Configuration reference](/docs/configuration/).
