---
title: Hardened deployment
description: Let invited people reach your Ahem through a Cloudflare Tunnel and Cloudflare Access, with no port open on your machine or router.
---

This page sets up Ahem on a machine at home so that you can reach it from anywhere, and a few people you invite can reach the owner web UI. Nothing listens on a public port of your network. An outbound connector from `cloudflared` keeps a tunnel open to Cloudflare, and Cloudflare sends only the paths listed below to Ahem.

## TL;DR

1. Add your domain to Cloudflare and open Zero Trust.
2. [Create the tunnel](#step-2-create-a-locally-managed-tunnel) with `cloudflared tunnel create ahem` and write `deploy/cloudflared/config.yml`.
3. [Create the Access application](#step-3-cloudflare-access-application-for-the-owner-ui) with an allow list and the two public paths.
4. Add the [edge rules](#step-4-edge-rules), at least the rate limit on the login forms.
5. Set `AHEM_PUBLIC_BASE_URL` and run `docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml up -d`.
6. In a private window, open `https://ahem.example.com/ui/login`: Access asks for your email, then Ahem asks you to sign in.

The setup is the Compose overlay `deploy/compose.cloudflared.yaml`. The project tests the network layout in continuous integration: Ahem publishes no host port, and an Ahem container started through the overlay answers only on the private network. The tunnel, Access and the edge rules are not tested by the project yet. The last section lists exactly what is checked.

## What changes

- Ahem publishes no host port. The `ahem` service has no `ports` entry when you start with the overlay, so `AHEM_HTTP_BIND` and `AHEM_HTTP_PORT` do not apply.
- `cloudflared` is the only service that carries public traffic to Ahem. It connects outwards and needs no inbound port.
- Cloudflare Access asks each visitor to prove who they are before the owner web UI loads.
- Ahem's own protection still applies behind Access: the password, the TOTP second factor and the login lockout.

## Who can reach what

| Path | Reaches Ahem | Protection in front of Ahem | Why |
| --- | --- | --- | --- |
| `/public/media/*` | Yes | No Access check. Each link is signed and expires (15 minutes by default). | Instagram downloads media without logging in. The signature is the protection. Cloudflare's edge country rules and bot rules must not block it (see the edge rules below). |
| `/oauth/callback/*` | Yes | No Access check. Ahem's single-use `state` value and its rate limit protect it. | The network sends the browser back here with a plain GET. If Access stood in front, a browser without an Access session would see Access's login page instead of Ahem's callback. |
| `/public/uploads/*` | No, unless you opt in | No Access check. Each upload needs a signed ticket that names one file and expires (15 minutes by default). | Only an agent that [uploads media over MCP](/docs/mcp/#upload-media) from outside your network needs it. See "Command line and MCP clients". |
| `/ui/*`, `/_static/*`, `/oauth/authorize` | Yes, after Access | Cloudflare Access with an allow list, then Ahem's own sign-in | The owner web UI, the consent page and the device sign-in page (`/ui/device`). |
| `/api/*`, `/q/openapi`, `/oauth/register`, `/oauth/token`, `/oauth/revoke`, `/oauth/device_authorization`, `/.well-known/oauth-authorization-server` | No, unless you opt in | See "Command line and MCP clients" | Friends do not need them. A client behind Access also needs a proxy credential. |
| `/mcp/*` | No | Not routed | The MCP server is a separate process (`ahem-mcp`). The tunnel does not route to it, even when the stack runs it with the `mcp` profile. |
| `/q/health/*` | Never | Not routed | Health is served by the management interface, which listens on loopback inside the container. The application port answers this path like any unknown one. |
| Anything else | No | Answered with 404 by the connector | Only the rules in the connector configuration reach Ahem. |

## Step 1: Cloudflare account and domain

1. Create a Cloudflare account and add your domain. The example below uses `ahem.example.com`.
2. Open Zero Trust. Its free plan includes up to 50 users.
3. Make sure the hostname will be a proxied CNAME that points to `<TUNNEL_UUID>.cfargotunnel.com`. Step 2 creates that record for the tunnel. See the [tunnel setup guide](https://developers.cloudflare.com/tunnel/get-started/).

## Step 2: Create a locally managed tunnel

Run `cloudflared` on the machine that will host Ahem, once, to create the tunnel:

```shell
cloudflared tunnel login
cloudflared tunnel create ahem
cloudflared tunnel route dns ahem ahem.example.com
```

`cloudflared tunnel create` prints the tunnel UUID and writes a credentials file named after it in your cloudflared folder. `cloudflared tunnel route dns` creates the CNAME record for the hostname. Keep the credentials file private.

Then prepare the connector configuration:

1. Copy `deploy/cloudflared/config.example.yml` to `deploy/cloudflared/config.yml`.
2. Replace `<TUNNEL_UUID>` with the UUID and `ahem.example.com` with your hostname.
3. Move the credentials file to `deploy/cloudflared/<TUNNEL_UUID>.json`. The overlay mounts this folder into the connector.
4. Check the rules before you start: `cloudflared --config deploy/cloudflared/config.yml tunnel ingress validate`.

Both `config.yml` and the `.json` credentials file are ignored by git. Do not commit them, and do not paste them into an issue.

## Step 3: Cloudflare Access application for the owner UI

Access decides who may open the owner web UI. Create one self-hosted application for the whole hostname, so that every path that is not listed as public needs a sign-in.

1. In Zero Trust, go to **Access controls**, then **Applications**, and add a self-hosted application for `ahem.example.com`.
2. Under **Public path overrides** (edit the application, then **Destinations**, then **Manage public paths**), add `/public/media/*` and `/oauth/callback/*`. A matching request skips Access and every Access policy. Add nothing else.
3. Add one **Allow** policy. Put each invited person in **Include** with the **Emails** selector, one address per row. Do not use an email domain, and do not use **Everyone**.
4. Turn on **One-time PIN** as a login method, and put it in **Require**, not in **Include**. New Zero Trust organizations do not add it automatically. Friends then sign in with a code sent to their email, and they do not need a Cloudflare account. With the emails in **Include** and the login method in **Require**, a code only helps someone who is on the list.
5. Choose a short session duration for the application, for example a few hours. Shorter sessions mean more sign-ins.
6. Note the **application audience (AUD) tag** on the application's settings page. Set it, and your team name, in `deploy/cloudflared/config.yml` under `originRequest.access`. This makes the connector refuse requests to the owner UI that do not carry a valid Access token, even if the Access check at the edge was skipped.
7. Make Ahem check the token too: see [Verify the Access assertion at the origin](/docs/self-hosting/public-access/#verify-the-access-assertion-at-the-origin). It also covers a request that reaches Ahem without passing the connector, and binds the sign-in to your own address.

Leave **Require Access protection** (block every hostname that has no Access application) off for this setup. Its exemptions apply per hostname, not per path, and this hostname has public paths.

Access only decides who reaches the sign-in page: each person still needs their own Ahem account ([Users and invitations](/docs/self-hosting/users/)). When Ahem [verifies the Access assertion](/docs/self-hosting/public-access/#verify-the-access-assertion-at-the-origin), put the address each person was invited with in the allow list, because their sign-in is bound to it.

## Step 4: Edge rules

These rules run in Cloudflare, before a request reaches the tunnel. Ahem does not enforce them.

- **Rate limit the login forms.** The owner's password form posts to `/ui/j_security_check` and the TOTP form posts to `/ui/login/totp`. Create one rate limiting rule for those two POST requests, counted per IP address. The Free plan allows one rate limiting rule. Cloudflare's own Free-plan example is 5 requests in 10 seconds with a 10-second block, and you can use that shape. Ahem also limits login attempts itself (`AHEM_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE`). A rate limiting rule that covers the whole hostname also counts the API and MCP calls of the CLI and of agents (a kit import makes about three requests per media file), so either scope the rule to the login paths or exclude `/api/` and `/mcp`.
- **Country allow list.** If you want only some countries to reach the owner UI, use a custom rule on `ip.src.country`. Country blocking in IP Access rules needs an Enterprise plan. The Free plan allows five custom rules. The rule must exclude `/public/media/`, because Instagram's servers are not in your country. For example, block the request when the path does not start with `/public/media/` and the country is not in your list. Check the expression in the dashboard's preview before you turn it on. A friend who travels may be blocked.
- **Bot protection.** On the Free plan, Bot Fight Mode cannot be skipped for one path. Leave it off for this hostname, because it can challenge the Instagram fetcher. On the Pro plan and above, Super Bot Fight Mode can be skipped for `/public/media/` with a Skip rule. Check that Instagram can still fetch an image after you change bot rules.

## Step 5: Start the stack

Set these values in `deploy/.env`. Copy `deploy/.env.example` first if you have not.

```dotenv
AHEM_PUBLIC_BASE_URL=https://ahem.example.com
```

Then start Ahem and the connector:

```shell
docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml up -d
```

Check the result:

- `docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml ps` lists `ahem` with no published port.
- `docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml logs cloudflared` shows the connector starting. Look for connection messages. If you see errors about the credentials file or the config, fix the paths in `config.yml`.
- In a private browser window, open `https://ahem.example.com/ui/login`. Access should ask for your email, and after the code, Ahem's sign-in page should appear.
- Open a path that is not listed, for example `https://ahem.example.com/api/v1/` or `https://ahem.example.com/q/health/live`. The connector answers 404.

The server image has no shell ([Hardening](/docs/self-hosting/hardening/)). To check on Ahem, read `docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml logs ahem` or run the same command with `exec ahem /work/healthcheck --print`. Do not add a `ports` entry to make the server reachable locally.

## Secrets from files only

Every secret can come from a mounted file, so that `deploy/.env` holds paths and no secret value. This needs an image that includes the fix of [issue 188](https://github.com/omatheusmesmo/ahem/issues/188): older ones do not start with `AHEM_SESSION_ENCRYPTION_KEY_FILE` or `AHEM_DB_MIGRATION_PASSWORD_FILE`.

A variable `X_FILE` behaves like the variable `X` with the content of the file, without its trailing line breaks. When both are set, the file wins. The exception is PostgreSQL, which refuses to start when both `POSTGRES_PASSWORD` and `POSTGRES_PASSWORD_FILE` are set.

Create one file per secret in `deploy/secrets/`, which git ignores. The files must be readable by the user inside each container.

```shell
mkdir -m 700 deploy/secrets
openssl rand -base64 32 > deploy/secrets/db_owner_password
openssl rand -base64 32 > deploy/secrets/db_runtime_password
openssl rand -base64 32 > deploy/secrets/session_key
openssl rand -base64 32 > deploy/secrets/media_key
openssl rand -base64 32 > deploy/secrets/vault_key_1
echo "ahm_$(openssl rand -base64 32 | tr '+/' '-_' | tr -d '=')" > deploy/secrets/bootstrap_api_key
chmod 644 deploy/secrets/*
```

Then run `ahem admin hash-password --username admin` and put the hash it prints into `deploy/secrets/admin_password_hash`, without quotes.

On an installation that already has data, do not generate new values: write the current database passwords, vault keys and other secrets from `deploy/.env` into the files. A new vault key cannot read the stored tokens, and PostgreSQL keeps the password it was initialised with.

The `700` mode of the folder keeps other users of the machine out, and `chmod 644 deploy/secrets/*`, run again after you add a file, lets the container users read them.

In `deploy/.env`, remove the plain values (or leave them empty) and set the paths.

```dotenv
AHEM_DB_RUNTIME_USER=ahem_app
AHEM_DB_RUNTIME_PASSWORD_FILE=/run/secrets/db_runtime_password
AHEM_DB_MIGRATION_PASSWORD_FILE=/run/secrets/db_owner_password
POSTGRES_PASSWORD_FILE=/run/secrets/db_owner_password
AHEM_SESSION_ENCRYPTION_KEY_FILE=/run/secrets/session_key
AHEM_PUBLIC_MEDIA_SIGNING_KEY_FILE=/run/secrets/media_key
```

Then add `deploy/compose.secrets.yaml`, which mounts the files and names the ones that `compose.yaml` does not pass through:

```yaml
services:
  ahem:
    environment:
      AHEM_BOOTSTRAP_API_KEY_FILE: /run/secrets/bootstrap_api_key
      AHEM_ADMIN_PASSWORD_HASH_FILE: /run/secrets/admin_password_hash
      AHEM_VAULT_KEYS_1_FILE: /run/secrets/vault_key_1
    secrets:
      - db_runtime_password
      - db_owner_password
      - session_key
      - media_key
      - vault_key_1
      - bootstrap_api_key
      - admin_password_hash
  postgres:
    secrets:
      - db_runtime_password
      - db_owner_password
  database-role:
    secrets:
      - db_runtime_password
      - db_owner_password

secrets:
  db_runtime_password:
    file: ./secrets/db_runtime_password
  db_owner_password:
    file: ./secrets/db_owner_password
  session_key:
    file: ./secrets/session_key
  media_key:
    file: ./secrets/media_key
  vault_key_1:
    file: ./secrets/vault_key_1
  bootstrap_api_key:
    file: ./secrets/bootstrap_api_key
  admin_password_hash:
    file: ./secrets/admin_password_hash
```

Network client secrets and the webhook secret work the same way: add `AHEM_NETWORKS_<NETWORK>_CLIENT_SECRET_FILE` or `AHEM_NOTIFY_WEBHOOK_SECRET_FILE` with its mounted file. Start the stack with all the files:

```shell
docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml -f deploy/compose.secrets.yaml up -d
```

Pass `-f deploy/compose.secrets.yaml` to every later `docker compose` command of this page too. After you revoke the bootstrap key, remove its variable, its secret and its file.

## Command line and MCP clients

By default the API and the OAuth endpoints are not routed, so none of the Ahem command-line or MCP clients can use this tunnel. If you opt in, the `ahem` CLI and `ahem-mcp` send the Access credential as described in [CLI and MCP clients behind a proxy](/docs/self-hosting/public-access/#cli-and-mcp-clients-behind-a-proxy). Ahem checks the Access token on these paths only when you [add them to the verified paths](/docs/self-hosting/public-access/#which-paths).

If you need the API from outside, create a separate Access application for the API paths only. Its policy decides how a caller gets in. Access applies the more specific path rule first, so the API application takes precedence over the owner UI application for those paths.

- **Automation that you own.** Use a **Service Auth** policy with a service token. A service token is a static pair of headers, `CF-Access-Client-Id` and `CF-Access-Client-Secret`, for automated workflows where no person is present. Its default duration is one year. Use a short duration, one token per client, rotate it, and revoke it individually. With strict service token authentication (the default for organizations created on or after 2026-10-05), Access answers 401 or 403 instead of a login redirect.
- **A person on a command line.** Use an **Allow** policy with the same allow list as the owner UI. `cloudflared access login https://ahem.example.com` opens the normal Access sign-in and returns a token tied to that person. It is valid for the session duration of the application. Send it in the `cf-access-token` header, or print it with `cloudflared access token -app=https://ahem.example.com`. A service token is not the way to give a person access from a command line.

Uncomment the opt-in rule in `config.yml` only after you have created that application. Keep the list of paths in that rule as short as you can.

An agent that [uploads media over MCP](/docs/mcp/#upload-media) sends the file to `PUT /public/uploads/{ticket}` on `AHEM_PUBLIC_BASE_URL`. That request carries no Ahem credential and no Access credential: the signed ticket is the authorization ([Uploads](/docs/self-hosting/public-access/#uploads)). To allow it:

1. Uncomment the `^/public/uploads/` rule in `config.yml`.
2. Add `/public/uploads/*` to the public paths of the Access application of Step 3.
3. Send one file and check that the answer is `201`. A sign-in page in the answer means step 2 is missing, and a `404` from the connector means step 1 is missing.

Cloudflare refuses a request body above the limit of your plan (100 MB on the Free plan). Send a larger file with `ahem media upload` on a private address.

A proxy credential never replaces Ahem's own authentication. Behind Access, the API key, or Ahem's built-in OAuth server with PKCE, still decides what the caller may do.

Two Cloudflare features are not used here:

- **Access managed OAuth** (changelog of 2026-03-20) lets Access act as an OAuth server for non-browser clients. Cloudflare made it opt-in because it changes the 401 responses of applications that run their own OAuth server, which Ahem does. Keep it off for the Ahem application: Ahem does not accept the Access identity in place of its own authentication. The result for a hosted MCP client is that it is not supported behind Access today. Either keep `/mcp` private, or accept the public OAuth endpoints as the only layer. Accepting them means any client on the internet can reach the sign-in endpoints of Ahem.
- **Access mTLS** requires an Enterprise or pay-as-you-go Zero Trust plan, and it is not part of the Free plan. Zone-level mTLS with a Cloudflare-managed certificate authority is available on every plan, but this page does not set it up.

## What the containers can reach

The overlay does not stop `ahem` or `cloudflared` from connecting to your home network. Add the firewall rules in [Network isolation](/docs/self-hosting/network-isolation/), which cover the subnets of both.

## What outsiders can learn

- **DNS.** The hostname is public. Its DNS record is a proxied CNAME to `<TUNNEL_UUID>.cfargotunnel.com`, and that record does not reveal your home address.
- **Certificate Transparency.** Publicly trusted certificates are written to public logs. Whether your hostname appears in those logs depends on the kind of certificate Cloudflare issued for your zone. Assume that it might.
- **The protection.** Access and Ahem's own sign-in are the protection, not the hostname. Keep the password, the TOTP second factor and the recovery codes safe.

## Keep it hardened

- Do not add a `ports` entry and do not forward a port on your router. The overlay ignores `AHEM_HTTP_BIND`.
- Keep `TUNNEL_DISABLE_PATH_NORMALIZATION=false` in the overlay. With normalization on, a path such as `/public/media/../ui/...` is cleaned before the connector matches the rules, so it reaches the `/ui` rule that requires Access.
- Keep `access.required` on the owner UI rule. Do not remove it to make a test pass.
- Keep Ahem's second factor (TOTP) on, as described in [Public access](/docs/self-hosting/public-access/).
- Update the connector image when Renovate proposes it, and read the `cloudflared` release notes first.

## What the project checks, and what it does not

Two checks run on every pull request.

- **Static check** (the `containers` job). It renders the Compose files without starting anything. It checks that `ahem` and `cloudflared` publish no host port, that PostgreSQL stays off the edge network, that the connector is the only proxy Ahem trusts, and that the connector image is pinned by digest.
- **Runtime check** (the `overlay-isolation` job). It starts PostgreSQL and Ahem through the overlay, with the connector left out because it has no credentials in CI. It checks these things, in order:
  1. Ahem reports healthy through the health check that its image defines. This also shows that the forwarded-header settings of the overlay pass the startup check, which refuses to start when no trusted proxy is set.
  2. A small container on the private network gets an HTTP answer from Ahem.
  3. Docker lists no port binding for `ahem` or `postgres`.
  4. The CI runner cannot connect to port 8080 or 5432 on `127.0.0.1` or on its own non-loopback address. The connection must be refused, not time out.

  The image is the `dev` image that `main` publishes, pinned by digest in the workflow, not the release tag in `deploy/.env.example`. The check is about network layout and proxy settings, not about the code of a given release.

The runtime check does not start the tunnel, does not reach the hostname, does not test Access or the edge rules, and does not run the connector. It proves only that the host has no published port. A Linux host can still reach a container's address on its Docker network. That is not a published port, and the check does not claim otherwise.

The connector's memory limit (128 MB) is a starting value. It has not been measured on the Orange Pi 5.

## References

- [Cloudflare Tunnel: locally managed configuration file](https://developers.cloudflare.com/tunnel/features/locally-managed-tunnels/configuration-file/)
- [Cloudflare Tunnel: origin parameters, including Protect with Access](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/configure-tunnels/origin-parameters/)
- [Cloudflare Tunnel: path normalization](https://developers.cloudflare.com/changelog/post/2026-10-22-cloudflared-path-normalization/)
- [Access: self-hosted applications and public path overrides](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/self-hosted-public-app/)
- [Access: one-time PIN login](https://developers.cloudflare.com/cloudflare-one/integrations/identity-providers/one-time-pin/)
- [Access: service tokens and strict service token authentication](https://developers.cloudflare.com/cloudflare-one/access-controls/service-credentials/service-tokens/)
- [Access: authenticate agents and command-line clients](https://developers.cloudflare.com/cloudflare-one/access-controls/authenticate-agents/)
- [Access: managed OAuth](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/managed-oauth/)
- [Access: mutual TLS](https://developers.cloudflare.com/cloudflare-one/access-controls/service-credentials/mutual-tls-authentication/)
- [Cloudflare HTTP headers reference](https://developers.cloudflare.com/fundamentals/reference/http-headers/)
