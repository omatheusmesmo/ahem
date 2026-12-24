---
title: Network isolation
description: Which networks the containers join, where Ahem connects to, and how to keep it away from your home network.
---

If someone ever takes over the server container through a flaw in a dependency or a parser, the network decides what they can reach next. The Compose file limits what one container can reach from another. Your firewall has to do the rest, because Compose cannot express "the internet but not my home network".

## TL;DR

1. Read the [outbound destinations](#outbound-destinations) of what you enable.
2. On an earlier stack, [remove the containers and networks once](#upgrading-an-existing-stack). Do not add `-v`.
3. In the [firewall rules](#block-the-home-network), replace `192.168.1.1` with your DNS resolver.
4. Load them as root, with `iptables` or with `nftables`.
5. [Check the result](#check-the-result): your router reports `blocked` and `api.x.com` reports `reachable`.

## What the Compose file does

| Network | Members | Way out |
| --- | --- | --- |
| `backend` (`ahem_backend`) | `ahem`, `postgres`, `database-role` | None. It is `internal`, so it has no default route. |
| `default` (`ahem_default`) | `ahem`, and `ahem-mcp` with the [`mcp` profile](/docs/self-hosting/#run-the-mcp-server) | Yes. Its subnet is `AHEM_EGRESS_SUBNET` (default `172.30.251.0/28`), IPv4 only. |
| `edge` (`ahem_edge`, [tunnel overlay](/docs/self-hosting/hardened-deployment/) only) | `ahem`, `cloudflared` | Yes. Its subnet is `AHEM_EDGE_SUBNET` (default `172.30.250.0/29`). |

PostgreSQL is only on `backend`: it has no published port and cannot open a connection to the internet or to your LAN. An internal network still has an address on the host, so a container on it can reach services that the host itself listens on for all addresses. Docker's [`isolated` gateway mode](https://docs.docker.com/engine/network/port-publishing/#gateway-modes) removes that address. The Compose file does not set it, because this project has not tried it. A service you add to the stack without a `networks` entry joins `default`, not `backend`, so it cannot reach PostgreSQL.

Both `ahem` and `postgres` run with `no-new-privileges` and a process limit (`pids_limit`), next to their memory limits.

### Upgrading an existing stack

The `default` network of an earlier stack has a different subnet, and Compose does not always recreate a network that already exists. Remove the containers and networks once, then start again. The volumes stay:

```shell
docker compose -f deploy/compose.yaml down
docker compose -f deploy/compose.yaml up -d
```

Do not add `-v`: it deletes the database and the media. If you trust a proxy by the gateway address of `ahem_default`, update `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` (see [Which address to trust](/docs/self-hosting/public-access/#which-address-to-trust)).

## Outbound destinations

These are the connections the server container opens. Everything uses HTTPS on port 443 unless the table says otherwise. You only need the rows for what you enable.

| When | Destination | Used for |
| --- | --- | --- |
| X enabled | `api.x.com` | Token exchange, posting, media upload, metrics |
| LinkedIn enabled | `www.linkedin.com` | Token exchange |
| LinkedIn enabled | `api.linkedin.com` | Posting, profile, analytics |
| LinkedIn enabled | The host in the upload URL that LinkedIn returns (allow `*.linkedin.com`) | Image, document and video upload |
| Instagram enabled | `api.instagram.com`, `graph.instagram.com` | Token exchange, publishing, insights |
| YouTube enabled | `oauth2.googleapis.com` | Token exchange and revocation |
| YouTube enabled | `youtube.googleapis.com` | Publishing and metrics |
| YouTube enabled | `youtubeanalytics.googleapis.com` | Analytics |
| YouTube enabled | The host in the upload session URL that Google returns (`www.googleapis.com` or `youtube.googleapis.com`) | Resumable video upload |
| `AHEM_NOTIFY_WEBHOOK_URL` set | The host and port of that URL | Status notifications |
| A user sets a webhook (`PUT /api/v1/me/settings`) | The host and port of that URL | Their status notifications |
| `AHEM_VAULT_PROVIDER=vault-transit` | The host and port of `AHEM_VAULT_TRANSIT_URL` (often port 8200) | [Vault Transit](/docs/self-hosting/vault-transit/) |
| `AHEM_SECURITY_PROXY_ASSERTION_ENABLED=true` | The host of `AHEM_SECURITY_PROXY_ASSERTION_ISSUER`, or of `AHEM_SECURITY_PROXY_ASSERTION_JWKS_URI` when set | Signing keys of the proxy assertion |
| Always | Your DNS resolver, port 53 (UDP and TCP) | Name lookups |

The sign-in pages of the networks (`x.com`, `www.linkedin.com`, `www.instagram.com`, `accounts.google.com`) open in your browser, not from the container. Instagram downloading your media is an inbound connection to `AHEM_PUBLIC_MEDIA_BASE_URL` (unset, `AHEM_PUBLIC_BASE_URL`), and the container does not open a connection to that address.

With the tunnel overlay, the `cloudflared` container also needs `region1.v2.argotunnel.com` and `region2.v2.argotunnel.com` on port 7844 (TCP and UDP), and `<TEAM_NAME>.cloudflareaccess.com` on port 443 to check Access tokens. Cloudflare's [Tunnel with firewall](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/configure-tunnels/tunnel-with-firewall/) page has the full list.

The API hosts are the defaults in `application.properties`. The networks can change the upload hosts they hand out, so an allow list by name needs a check after an upload fails.

## Block the home network

The rules below let Ahem reach the internet and stop new connections from its subnets to private, carrier-grade NAT (which Tailscale uses) and link-local addresses, and to the device itself. Replies to connections opened towards Ahem still pass, so a browser or a reverse proxy can use the published port.

**Where these rules were tried:** not on a Docker host and not on a device. Both sets were loaded and exercised in throwaway Linux network namespaces that stand in for a container, the host and a LAN (`iptables` 1.8.13 with the `nf_tables` backend, `nftables` 1.1.7). Run the [check](#check-the-result) on your machine.

They are for **rootful Docker**. Before you load them:

- Replace `192.168.1.1` with your DNS resolver. Docker sends lookups from the container's own network, so blocking a resolver on your LAN breaks every connection to a social network. On a system with `systemd-resolved`, `resolvectl status` shows the resolver. If your resolver is a public one, delete those lines.
- A webhook target or a Vault or OpenBao server on your LAN needs its own exception, for example `iptables -A AHEM-FORWARD -d 192.168.1.50 -p tcp --dport 8200 -j RETURN`. If it listens on this device, the exception belongs in `AHEM-INPUT` (the `input` chain with nftables). A container you add to the `default` network needs none.
- Keep the subnets equal to `AHEM_EGRESS_SUBNET` and `AHEM_EDGE_SUBNET`. The second one is used only by the tunnel overlay.
- The rules are IPv4. The `default` network has IPv6 turned off. If you turn IPv6 on anywhere in the stack, add matching IPv6 rules.

Two chains are needed. Traffic that leaves the device is forwarded, and traffic to the device itself (its SSH server, its router-facing address, the bridge gateway) is input.

### iptables

Docker processes the `DOCKER-USER` chain before its own forwarding rules ([Docker and iptables](https://docs.docker.com/engine/network/firewall-iptables/)). Save this as `/usr/local/sbin/ahem-egress.sh` and run it as root:

```bash
#!/usr/bin/env bash
set -euo pipefail

subnets="172.30.251.0/28 172.30.250.0/29"
private="10.0.0.0/8 172.16.0.0/12 192.168.0.0/16 169.254.0.0/16 100.64.0.0/10"
resolver="192.168.1.1"

iptables -N AHEM-FORWARD 2>/dev/null || iptables -F AHEM-FORWARD
iptables -N AHEM-INPUT 2>/dev/null || iptables -F AHEM-INPUT

# Replies to connections that were opened towards Ahem, for example from a browser on the LAN.
iptables -A AHEM-FORWARD -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN
iptables -A AHEM-INPUT -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN

# Containers of the stack talking to each other, for example the tunnel connector and Ahem.
for subnet in $subnets; do
    iptables -A AHEM-FORWARD -d "$subnet" -j RETURN
done

# Exceptions. The first pair lets the LAN resolver answer DNS. Add your own here.
for protocol in udp tcp; do
    iptables -A AHEM-FORWARD -d "$resolver" -p "$protocol" --dport 53 -j RETURN
    iptables -A AHEM-INPUT -d "$resolver" -p "$protocol" --dport 53 -j RETURN
done

for range in $private; do
    iptables -A AHEM-FORWARD -d "$range" -j DROP
done
iptables -A AHEM-INPUT -m conntrack --ctstate NEW -j DROP

for subnet in $subnets; do
    iptables -C DOCKER-USER -s "$subnet" -j AHEM-FORWARD 2>/dev/null || iptables -I DOCKER-USER -s "$subnet" -j AHEM-FORWARD
    iptables -C INPUT -s "$subnet" -j AHEM-INPUT 2>/dev/null || iptables -I INPUT -s "$subnet" -j AHEM-INPUT
done
```

`iptables` rules are lost on reboot. A unit such as `/etc/systemd/system/ahem-egress.service` applies them again after Docker starts (`systemctl enable --now ahem-egress`):

```ini
[Unit]
Description=Keep Ahem off the home network
After=docker.service
Requires=docker.service
PartOf=docker.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/bin/bash /usr/local/sbin/ahem-egress.sh

[Install]
WantedBy=docker.service
```

### nftables

Use this instead of the script when you manage the firewall with `nftables`, including when Docker runs with its experimental nftables backend, which has no `DOCKER-USER` chain ([Docker with nftables](https://docs.docker.com/engine/network/firewall-nftables/)). A separate table works beside Docker's rules: a `drop` in any chain is final. Save it as `/etc/ahem-egress.nft` and load it with `nft -f /etc/ahem-egress.nft`:

```text
table inet ahem_egress
delete table inet ahem_egress

table inet ahem_egress {
    set ahem_subnets {
        type ipv4_addr
        flags interval
        elements = { 172.30.251.0/28, 172.30.250.0/29 }
    }

    set private_ranges {
        type ipv4_addr
        flags interval
        elements = { 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16, 100.64.0.0/10 }
    }

    chain forward {
        type filter hook forward priority filter - 10; policy accept;
        ip saddr != @ahem_subnets return
        ct state established,related return
        ip daddr @ahem_subnets return
        # Exceptions. The LAN resolver answers DNS. Add your own here.
        ip daddr 192.168.1.1 udp dport 53 return
        ip daddr 192.168.1.1 tcp dport 53 return
        ip daddr @private_ranges drop
    }

    chain input {
        type filter hook input priority filter - 10; policy accept;
        ip saddr != @ahem_subnets return
        ct state established,related return
        ip daddr 192.168.1.1 udp dport 53 return
        ip daddr 192.168.1.1 tcp dport 53 return
        ct state new drop
    }
}
```

To keep it across reboots, add `include "/etc/ahem-egress.nft"` to your `nftables` configuration. A configuration that starts with `flush ruleset` also removes Docker's rules when you reload it, so restart Docker afterwards.

### Check the result

The server image has no shell, so a second container shares its network. The first check must report `blocked` and the second `reachable`. Use your router's address and a port it serves:

```shell
ahem="container:$(docker compose -f deploy/compose.yaml ps -q ahem)"
docker run --rm --network "$ahem" alpine nc -z -w 5 192.168.1.1 80 && echo reachable || echo blocked
docker run --rm --network "$ahem" alpine nc -z -w 5 api.x.com 443 && echo reachable || echo blocked
```

## Docker socket and rootless engines

- Never mount the Docker or Podman socket into a container of this stack. Whoever can write to the socket controls the host, and no network rule helps then. Ahem does not need it.
- Prefer [rootless Docker](https://docs.docker.com/engine/security/rootless/) or rootless Podman where the device allows it, so that a container escape lands in an unprivileged account. The rules above do not apply to a rootless engine: its traffic leaves as ordinary connections of that user, without the container subnet. Filter the output of a user dedicated to Ahem instead. This project has not tried that setup. Rootless engines also need cgroup v2 delegation for the memory and process limits to apply.

## What the project checks

- The `containers` job renders the Compose files and checks the networks, that PostgreSQL has no published port, `no-new-privileges`, the process limits and that no service mounts an engine socket.
- The `overlay-isolation` job starts the stack and checks that `ahem` can open an outbound connection while PostgreSQL has no default route and cannot.
- The native end-to-end scenario runs with the same two-network layout and checks that the server reaches PostgreSQL and the stubbed networks.

None of them tests the firewall rules on this page.
