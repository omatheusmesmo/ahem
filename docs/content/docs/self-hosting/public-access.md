---
title: Public access
description: Expose only the public media gateway and the OAuth callback.
---

Instagram downloads images and Reel videos from an https URL while Ahem is publishing. Those URLs are signed, last 15 minutes by default (`AHEM_PUBLIC_MEDIA_TTL`), and stop working when the publication leaves `PUBLISHING`. Reel video and optional cover links use a 25-hour lifetime so Meta can finish processing after Ahem submits the container. Responses send `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.

Prepare a JPEG from a PNG slide with the authenticated `POST /api/v1/media/{id}/variants/jpeg` endpoint. Ahem stores the result as a content-addressed variant and the signed `jpeg` link serves it without changing the original asset. Reel cover images are converted and cached automatically as a separate JPEG variant, preserving portrait covers such as 9:16. Set `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` (default `#FFFFFF`) and `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` (default `0.92`) to tune both conversions.

The server itself stays on loopback (`AHEM_HTTP_BIND=127.0.0.1`). A reverse proxy or an outbound tunnel publishes exactly two prefixes:

- `/public/media/` for the signed files
- `/oauth/callback/` for the OAuth redirect

`/api`, `/mcp` and `/ui` stay private. Do not put the whole origin on the internet.

`AHEM_PUBLIC_BASE_URL` is the https origin of that tunnel, with no trailing path unless Ahem is mounted there. Instagram is enabled with `AHEM_NETWORKS_INSTAGRAM_ENABLED=true`. If that flag is on and the base URL is not https, the process logs a warning and the readiness check `Public media gateway` repeats it. Readiness stays up so you can still sign in and fix the URL.

Generate the signing key once and keep it with the other secrets:

```shell
openssl rand -base64 32
```

Set it as `AHEM_PUBLIC_MEDIA_SIGNING_KEY`. Replacing the key drops every link that has not expired yet. It does not re-encrypt stored files.

## Cloudflare Tunnel

`cloudflared` has an arm64 build, which matches the Orange Pi. Run the connector on the same machine as Ahem and match paths in order. A trailing rule that returns 404 keeps every other path off the tunnel. The example below is the minimal public-prefix rule set. To also protect the owner UI with Cloudflare Access, and to run Ahem with no host port at all, follow [Hardened deployment](/docs/self-hosting/hardened-deployment/) instead:

```yaml
ingress:
  - hostname: ahem.example.com
    path: ^/public/media/
    service: http://127.0.0.1:8080
  - hostname: ahem.example.com
    path: ^/oauth/callback/
    service: http://127.0.0.1:8080
  - service: http_status:404
```

Then set `AHEM_PUBLIC_BASE_URL=https://ahem.example.com`.

Cloudflare appends the visitor address to `X-Forwarded-For`, after any value the visitor supplied, and tells the origin the scheme with `X-Forwarded-Proto`. Ahem ignores both headers unless proxy forwarding is enabled. To use the appended address for rate limits, audit rows and the public media access log, and to have cookies carry the `Secure` flag, set in `deploy/.env`:

```dotenv
QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING=true
QUARKUS_HTTP_PROXY_ALLOW_X_FORWARDED=true
QUARKUS_HTTP_PROXY_TRUSTED_PROXIES=<address of the connector, see "Which address to trust">
QUARKUS_HTTP_PROXY_X_FORWARDED_FOR_INDEX=1
```

`QUARKUS_HTTP_PROXY_X_FORWARDED_FOR_INDEX=1` selects the rightmost value, the one Cloudflare appended, and ignores a client-supplied leftmost value. Reading Cloudflare's `CF-Connecting-IP` through an `io.quarkus.vertx.http.XForwardedForSelector` bean is an alternative, but that selector is not wired to configuration yet; it is a follow-up.

## Reverse proxy

The same two prefixes, and nothing else, if a proxy on the host terminates TLS:

```nginx
location /public/media/ {
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
location /oauth/callback/ {
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
location / {
    return 404;
}
```

`$proxy_add_x_forwarded_for` appends the real client address after any value the client supplied. With the four `QUARKUS_HTTP_PROXY_*` settings from the Cloudflare section and `QUARKUS_HTTP_PROXY_X_FORWARDED_FOR_INDEX=1`, Ahem uses the appended address and ignores the client-supplied one. Leaving forwarding off is the safe default and makes Ahem use the connection peer for every client.

## Which address to trust

Quarkus honours forwarded headers only from a peer listed in `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES`. A proxy on the host reaches the container through the Docker bridge gateway, `172.30.251.1` with the default `AHEM_EGRESS_SUBNET`, not `127.0.0.1`. Check it with:

```shell
docker network inspect ahem_default -f '{{range .IPAM.Config}}{{.Gateway}}{{end}}'
```

Set `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` to that address and trust only the proxy. A client that can reach the port directly could otherwise choose its own address and defeat the rate limits and the audit log. Keep `AHEM_HTTP_BIND=127.0.0.1` so nothing else connects to Ahem.

A `cloudflared` connector running as a container on the same Compose network (`ahem_default`) does not arrive through the gateway either. Docker gives that container its own address on the network, and that is the peer Ahem sees. Trust that container's address, or the network subnet, which Quarkus accepts in CIDR notation:

```shell
docker network inspect ahem_default -f '{{range .IPAM.Config}}{{.Subnet}}{{end}}'
```

The subnet covers every container on that network, so keep only containers you trust there. Docker assigns a container its address, and that address can change when the container is recreated. The subnet stays fixed while the network exists.

Ahem refuses to start when `QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING` is `true` and `QUARKUS_HTTP_PROXY_TRUSTED_PROXIES` is empty. Without that list Quarkus trusts every peer to set `X-Forwarded-For`, so any client could choose the address that the rate limits and the audit log record. The startup error names the setting and does not print any secret.

## Rate limits

Ahem limits the surfaces that anonymous visitors and credential checks can reach. Each limit counts per key (usually the client address), and each surface has an instance-wide backstop that caps everyone together, so rotating addresses does not bypass it. An IPv6 address counts by its /64 prefix, so one host cannot multiply its quota inside its own prefix. Health checks are never limited.

| Surface | Requests covered | Limit per key | Key | Instance backstop |
|---|---|---|---|---|
| Web sign-in | `POST /ui/j_security_check`, `POST /ui/login/totp` | 5 per minute | client address | 50 per minute |
| Anonymous sign-in pages | `GET /ui/login`, `GET /ui/session-expired` | 30 per minute | client address | none |
| Token endpoint | `POST /oauth/token` | 10 per minute | client address | 100 per minute |
| Token revocation | `POST /oauth/revoke` | 10 per minute | client address | 100 per minute |
| Client registration | `POST /oauth/register` | 3 per minute | client address | 30 per minute and 50 per day |
| OAuth callback | `GET /oauth/callback/*` | 10 per minute | client address | 100 per minute |
| OAuth metadata | `GET /.well-known/oauth-authorization-server` | 30 per minute | client address | none |
| Invalid public media links | `GET` and `HEAD /public/media/*` with a token that does not verify | 20 per minute | client address | 200 per minute |
| Unauthenticated API traffic | 401 responses on `/api/*`, `/mcp/*` and `/q/openapi` | 10 per minute | client address | 100 per minute |
| Authenticated API traffic | `/api/*` with a valid API key or OAuth grant | 300 per minute | API key or OAuth grant | 3000 per minute |
| TOTP confirmation | `POST /ui/security/totp/confirm` | 5 per minute | signed-in user | none |
| Password checks | Sign-in while the hashing queue is full | 4 queued checks | none | refused with `Retry-After: 5` |

A refused request gets `429` with a `Retry-After` header. API and OAuth paths answer with an `application/problem+json` document (RFC 9457) that has `type`, `title`, `status`, `detail` and `instance`. The `detail` names the surface that refused the request and says when to retry. `/ui/*` pages render a sign-in style page with the same explanation. Sign-in failures never say whether an account exists. Each refusal is written to the audit log as `RATE_LIMITED`, at most once per surface and client address in each `ahem.security.rate-limit.audit-window` (default `PT5M`). The whole instance writes at most `ahem.security.rate-limit.audit-instance-per-window` such rows per window (default `100`); past that, one summary row per window names the cap, so a flood cannot grow the audit table.

Every limit is set with an environment variable named after its key, for example `AHEM_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE`. `deploy/.env.example` lists them all with the defaults. The store that keeps the counters is bounded by `QUARKUS_RATE_LIMITER_MAX_SIZE` (default `2048` entries). When it is full, the least used per-key counters are evicted first. The instance backstops are kept outside that store, so rotating addresses cannot reset them.

The proxy and edge can shed floods before they reach the JVM. Ahem's own limits count the address that Ahem sees, so an edge limit is an extra layer, not a replacement. Behind a `cloudflared` tunnel, Ahem sees the connector and not the visitor, so add a rate limiting rule at Cloudflare for the public paths instead. On a reverse proxy on the host, nginx can cap the public media path per address:

```nginx
limit_req_zone $binary_remote_addr zone=ahem_public:10m rate=30r/m;

location /public/media/ {
    limit_req zone=ahem_public burst=20 nodelay;
    limit_req_status 429;
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
```

## CLI and MCP clients behind a proxy

If you publish `/api/*` behind an identity-aware proxy, the proxy wants its own credential on every request, next to the Ahem API key. The `ahem` CLI and the `ahem-mcp` server can send it as extra headers. This works with any such proxy. The examples use Cloudflare Access. The proxy credential only opens the edge: Ahem still checks the API key, or its own OAuth token with PKCE.

Choose by who is calling:

1. **A person:** a short lived token tied to their identity, printed by a command (the proxy token command). Nothing static is stored, the token expires with the proxy session, and removing the person from the proxy policy cuts them off.
2. **Unattended automation only:** a static pair of headers, such as a service token. Use a short duration, one token per client, and rotate and revoke it.

The headers are sent only to the origin you give as the server (scheme, host and port). `ahem auth login` also calls the OAuth endpoints, so keep `AHEM_PUBLIC_BASE_URL` equal to the URL the CLI uses, and route and allow those paths in the proxy too (see [Hardened deployment](/docs/self-hosting/hardened-deployment/)).

### A person: the proxy token command

With Cloudflare Access, sign in once in your browser, then let Ahem read the stored token:

```shell
cloudflared access login https://ahem.example.com
command -v cloudflared
```

Edit the CLI configuration file (`ahem config path` prints where it is) and add a `proxy` section:

```json
{
  "server": "https://ahem.example.com",
  "proxy": {
    "tokenCommand": {
      "header": "cf-access-token",
      "command": ["/usr/local/bin/cloudflared", "access", "token", "-app=https://ahem.example.com"],
      "timeoutSeconds": 30
    }
  }
}
```

How the command runs:

- It is a list: the program and each argument. No shell is involved, so quotes, `$`, pipes and `;` have no meaning.
- The program must be an absolute path. `PATH` is not searched, so a program planted in the current directory or earlier in `PATH` is never started.
- It gets no standard input. Its standard error is discarded. It must print the token alone on one line, at most 16 KiB, within `timeoutSeconds` (30 by default, 1 to 120). The output is treated as a secret and is never printed, not even when the command fails.
- `AHEM_API_KEY` and the `AHEM_PROXY_HEADER_*` variables are not passed on to it.
- It runs when a token is first needed. When the proxy answers with a redirect or a 401, it runs once more and the request is repeated once.

When the session has expired, the command or the proxy refuses: run `cloudflared access login` again. Run the token command yourself in a terminal to see its own error message.

**The configuration file is as sensitive as your shell profile.** Anyone who can edit it can make `ahem` run a program of their choice as you, the next time you use the CLI, and can point the CLI at another server to collect your credentials. Keep it writable only by you. Do not copy a configuration file from a source you do not trust.

### Automation: static headers

A header names where its value lives, never the value. Use `env` (an environment variable) or `file` (an absolute path):

```json
{
  "proxy": {
    "headers": [
      { "name": "CF-Access-Client-Id", "env": "CF_ACCESS_CLIENT_ID" },
      { "name": "CF-Access-Client-Secret", "file": "/etc/ahem/access-client-secret" }
    ]
  }
}
```

A variable named by `env` also has a `_FILE` form, as on the server: when `CF_ACCESS_CLIENT_ID_FILE` is set, the file it points to is read and wins over `CF_ACCESS_CLIENT_ID`. Trailing line breaks are dropped. An unreadable file or a missing value is an error.

Without a configuration file, set the variables below. They work for both `ahem` and `ahem-mcp`:

| Variable | Meaning |
| --- | --- |
| `AHEM_PROXY_HEADERS` | Comma separated header names, for example `CF-Access-Client-Id,CF-Access-Client-Secret`. |
| `AHEM_PROXY_HEADER_<NAME>` | The value of one header: the name in upper case with every other character turned into `_`, for example `AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_ID`. |
| `AHEM_PROXY_HEADER_<NAME>_FILE` | A file with that value. It wins over the variable. |
| `AHEM_PROXY_TOKEN_HEADER` | Header that carries the token of the token command. |
| `AHEM_PROXY_TOKEN_COMMAND` | The token command, comma separated: `/usr/local/bin/cloudflared,access,token,-app=https://ahem.example.com`. Write `\,` for a comma inside an argument. |
| `AHEM_PROXY_TOKEN_TIMEOUT_SECONDS` | Timeout of the token command, 1 to 120. |

In the CLI the variables add to the configuration file: a header named in `AHEM_PROXY_HEADERS` replaces the one of the same name in the file, and the token variables replace `tokenCommand`. `ahem-mcp` reads only the variables and refuses to start when they are wrong.

Values are never command line options, so they do not show up in the process list or the shell history. At most 10 headers can be set. Names must be HTTP token characters, and the headers Ahem owns (`Authorization`, `Cookie`, `Host`, `Content-Length`, `Content-Type`, `Accept`, `If-Match`, `X-Ahem-Totp` and the connection headers) are refused. Values must be a single line of printable ASCII.

Cloudflare Access can also read a service token from one header (`read_service_tokens_from_header`), as a JSON value with `cf-access-client-id` and `cf-access-client-secret`. Do not use `Authorization` for it, because Ahem's API key travels there: pick another header name and configure it like any static header.

### When the proxy refuses

The clients never follow a redirect from the API, so the API key is not sent to another origin. When the answer is a redirect, an HTML page where data was expected, or a 401 or 403 that does not come from Ahem, they say that a proxy answered and what to configure. The page itself is not printed. `ahem ... --verbose` prints each request line, the names of the secret headers and the response status, with every value shown as `****`.

Keep [Access managed OAuth](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/managed-oauth/) off for the Ahem application: Ahem runs its own OAuth server.

Reference pages: [service tokens](https://developers.cloudflare.com/cloudflare-one/access-controls/service-credentials/service-tokens/), [connect through Access with a CLI](https://developers.cloudflare.com/cloudflare-one/tutorials/cli/), [authenticate agents and command line clients](https://developers.cloudflare.com/cloudflare-one/access-controls/authenticate-agents/).
