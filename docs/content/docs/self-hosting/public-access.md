---
title: Public access
description: Expose only the public media gateway and the OAuth callback.
---

Instagram downloads images and Reel videos from an https URL while Ahem is publishing. Those URLs are signed, last 15 minutes by default (`AHEM_PUBLIC_MEDIA_TTL`), and stop working when the publication leaves `PUBLISHING`. Reel video and optional cover links use a 25-hour lifetime so Meta can finish processing after Ahem submits the container. Responses send `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.

## TL;DR

1. Generate a key with `openssl rand -base64 32` and set it as `AHEM_PUBLIC_MEDIA_SIGNING_KEY`.
2. Publish only `/public/media/` and `/oauth/callback/`, with a [Cloudflare Tunnel](#cloudflare-tunnel) or a [reverse proxy](#reverse-proxy).
3. Set `AHEM_PUBLIC_BASE_URL` to that `https` address, or `AHEM_PUBLIC_MEDIA_BASE_URL` when you open Ahem at another one.
4. If you turn on proxy forwarding, trust only your proxy's [address](#which-address-to-trust).
5. For Instagram, set `AHEM_NETWORKS_INSTAGRAM_ENABLED=true`.
6. Put no country block, bot challenge or login in front of `/public/media/`: [Meta has to reach it](#let-meta-reach-the-files).

Prepare a JPEG from a PNG slide with the authenticated `POST /api/v1/media/{id}/variants/jpeg` endpoint. Ahem stores the result as a content-addressed variant and the signed `jpeg` link serves it without changing the original asset. Reel cover images are converted and cached automatically as a separate JPEG variant, preserving portrait covers such as 9:16. Set `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` (default `#FFFFFF`) and `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` (default `0.92`) to tune both conversions.

The server itself stays on loopback (`AHEM_HTTP_BIND=127.0.0.1`). A reverse proxy or an outbound tunnel publishes exactly two prefixes:

- `/public/media/` for the signed files
- `/oauth/callback/` for the OAuth redirect

A third prefix, `/public/uploads/`, is also anonymous. Publish it only when agents [upload media over MCP](/docs/mcp/#upload-media) from outside your network: see [Uploads](#uploads).

`/api` and `/ui` stay private, and so does the separate MCP server (`/mcp`). Do not put the whole origin on the internet.

`AHEM_PUBLIC_MEDIA_BASE_URL` is the https origin of that tunnel, with no trailing path unless Ahem is mounted there. It defaults to `AHEM_PUBLIC_BASE_URL`, the address you open Ahem at, so set only the latter when both are the same. When you open Ahem on a private network name, keep it in `AHEM_PUBLIC_BASE_URL` and put the tunnel in `AHEM_PUBLIC_MEDIA_BASE_URL`: the tunnel then only has to publish `/public/media/`. Instagram is enabled with `AHEM_NETWORKS_INSTAGRAM_ENABLED=true`. If that flag is on and the media address is not https, the process logs a warning and the readiness check `Public media gateway` repeats it. Readiness stays up so you can still sign in and fix the URL.

Generate the signing key once and keep it with the other secrets:

```shell
openssl rand -base64 32
```

Set it as `AHEM_PUBLIC_MEDIA_SIGNING_KEY`. Replacing the key drops every link that has not expired yet. It does not re-encrypt stored files.

## Uploads

`PUT /public/uploads/{ticket}` takes a file without an API key. What protects it:

- a ticket signed with `AHEM_PUBLIC_MEDIA_SIGNING_KEY`, which only an `editor` credential gets
- a short lifetime, 15 minutes by default (`AHEM_MEDIA_UPLOAD_TICKET_TTL`)
- the ticket is bound to the owner, the size and the SHA-256 of one file, and anything else is refused
- the owner still has to be active and to have `editor` when the file arrives
- a ticket that does not verify gets the small body limit of every other route, and [rate limits](#rate-limits)

The body is as large as the file, so a body limit of a proxy in front of Ahem (`client_max_body_size` in nginx, the plan limit of Cloudflare) caps the file size. The address in the ticket is `AHEM_PUBLIC_BASE_URL`, so publish the prefix on that address: add a `^/public/uploads/` rule to the tunnel, or a `location /public/uploads/` to the proxy, like the two below.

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

Then set `AHEM_PUBLIC_BASE_URL=https://ahem.example.com`, or `AHEM_PUBLIC_MEDIA_BASE_URL=https://ahem.example.com` when you open Ahem at another address.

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

## Let Meta reach the files

Ahem does not send the file to Instagram. Meta's servers download it from the signed URL, from addresses in other countries and with no browser behind them. Whatever stands in front of `/public/media/` and refuses such a request makes the publication fail:

- a firewall rule that blocks or challenges by country
- a bot rule or a managed challenge, which a downloader cannot solve
- a login in front of the path, such as Cloudflare Access

The failure does not name its cause. Instagram accepts the post, tries to download the file, and then reports a processing error. On 2026-12-24 a Reel failed with `Media upload has failed with error code 2207076`, a code that is not in Meta's [error list](https://developers.facebook.com/docs/instagram-platform/instagram-graph-api/reference/error-codes/), because a country rule had answered Meta's downloader (user agent `facebookexternalhit`) with 403. The request never reached Ahem, so the Ahem log showed no download of that file.

On Cloudflare, add a custom rule **above** the others that takes this one path out of them:

```text
Expression: (http.host eq "ahem.example.com" and starts_with(http.request.uri.path, "/public/media/"))
Action:     Skip, all remaining custom rules
```

Opening the path this way is safe, because the signature protects the file and the path does not: a link that is unsigned, expired or of a publication that is not being published gets a 404 from Ahem, and wrong links are [rate limited](#rate-limits).

To check:

1. From a network that your rules would refuse, ask for a link that cannot exist: `curl -si https://ahem.example.com/public/media/not-a-token/check.mp4`. The answer must be Ahem's own `404` with `Content-Type: application/problem+json`, not a 403 and not a challenge page.
2. After a failed publication, look at the security events of the proxy for the path `/public/media/`. A refused download from Meta is listed there.

Then retry the publication: see [Retrying a failed post](/docs/networks/instagram/#retrying-a-failed-post).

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
| Web sign-in | `POST /ui/j_security_check`, `POST /ui/login/totp`, `POST /ui/invitation`, `POST /ui/invitation/confirm` | 5 per minute | client address | 50 per minute |
| Anonymous sign-in pages | `GET /ui/login`, `GET /ui/session-expired` | 30 per minute | client address | none |
| Token endpoint | `POST /oauth/token` | 10 per minute | client address | 100 per minute |
| Device sign-in request | `POST /oauth/device_authorization` | 5 per minute | client address | 30 per minute |
| Token revocation | `POST /oauth/revoke` | 10 per minute | client address | 100 per minute |
| Client registration | `POST /oauth/register` | 3 per minute | client address | 30 per minute and 50 per day |
| OAuth callback | `GET /oauth/callback/*` | 10 per minute | client address | 100 per minute |
| OAuth metadata | `GET /.well-known/oauth-authorization-server` | 30 per minute | client address | none |
| Invalid public media links | `GET` and `HEAD /public/media/*` with a token that does not verify | 20 per minute | client address | 200 per minute |
| Invalid upload tickets | `/public/uploads/*` with a ticket that does not verify | shares the limit of invalid public media links | client address | shares it |
| Unauthenticated API traffic | 401 responses on `/api/*`, `/mcp/*` and `/q/openapi` | 10 per minute | client address | 100 per minute |
| Authenticated API traffic | `/api/*` with a valid API key or OAuth grant | 300 per minute | API key or OAuth grant | 3000 per minute |
| TOTP confirmation | `POST /ui/security/totp/confirm` | 5 per minute | signed-in user | none |
| Device code entry | `POST /ui/device` and `POST /ui/device/decision` | 10 per minute | signed-in user | 30 per minute |
| Password checks | Sign-in while the hashing queue is full | 4 queued checks | none | refused with `Retry-After: 5` |

The two limits of unauthenticated API traffic behave differently. An address that has used up its own 10 is refused before any credential is looked at, so even a valid key from that address waits. The instance backstop of 100 never stops a valid API key or OAuth access token: while it is used up, requests are still authenticated, and only those that would answer `401` answer `429` instead. Bad tokens from many addresses therefore cannot lock you out of the API, CLI or MCP.

No path of Ahem ends in a slash. A read of `/ui/login/` is redirected to `/ui/login`, and a `POST` to `/ui/j_security_check/` or `/oauth/token/` is not found, so none of these limits has a second spelling to go around it. Write a rate rule at your proxy with "starts with", not "equals", so it does not depend on that.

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

## Verify the Access assertion at the origin

Cloudflare Access checks each visitor at the edge and adds a signed token, the assertion, to the request it forwards. Ahem can check that token itself. A route published without an Access application then stays closed, and each account can sign in only from its own identity. It is off by default.

```text
browser -> Cloudflare Access -> Cloudflare Tunnel -> Ahem
           who are you?                              1. is the assertion valid? (Cf-Access-Jwt-Assertion)
                                                     2. password, TOTP, lockout and rate limits
```

Access stays a second gate. It never replaces Ahem's own sign-in or an API key.

Create the Access application first ([Hardened deployment](/docs/self-hosting/hardened-deployment/)), then set in `deploy/.env`:

```dotenv
AHEM_SECURITY_PROXY_ASSERTION_ENABLED=true
AHEM_SECURITY_PROXY_ASSERTION_ISSUER=https://example.cloudflareaccess.com
AHEM_SECURITY_PROXY_ASSERTION_AUDIENCES=<AUD tag of the Access application>
AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL=you@example.com
```

| Variable | Default | Copy it from |
| --- | --- | --- |
| `AHEM_SECURITY_PROXY_ASSERTION_ENABLED` | `false` | |
| `AHEM_SECURITY_PROXY_ASSERTION_ISSUER` | none, required | The team domain of your Zero Trust organization, `https://<team-name>.cloudflareaccess.com`. It is the `iss` claim of the assertion. |
| `AHEM_SECURITY_PROXY_ASSERTION_AUDIENCES` | none, required | Zero Trust, **Access controls**, **Applications**, edit the application, **Additional settings**, **Application Audience (AUD) Tag**. One per application, separated by commas. |
| `AHEM_SECURITY_PROXY_ASSERTION_PATHS` | `/ui/*,/oauth/authorize` | The paths that your Access applications cover. A trailing `/*` covers the prefix and everything below it. |
| `AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL` | empty | The address you put in the Access allow list for yourself, if it differs from `AHEM_ADMIN_EMAIL`. |
| `AHEM_SECURITY_PROXY_ASSERTION_JWKS_URI` | the issuer followed by `/cdn-cgi/access/certs` | Leave it empty with Cloudflare Access. |
| `AHEM_SECURITY_PROXY_ASSERTION_CLOCK_SKEW` | `PT30S` | Tolerated clock difference, at most `PT5M`. |
| `AHEM_SECURITY_PROXY_ASSERTION_FETCH_TIMEOUT` | `PT5S` | Limit of one download of the keys, at most `PT30S`. |
| `AHEM_SECURITY_PROXY_ASSERTION_MIN_REFRESH_INTERVAL` | `PT30S` | Shortest time between two downloads. |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_MAX_AGE` | `PT1H` | Age after which the keys are downloaded again. |
| `AHEM_SECURITY_PROXY_ASSERTION_KEYS_HARD_MAX_AGE` | `PT24H` | Age at which keys that could not be downloaded again stop being trusted. At least the value above, at most `P7D`. |

The server refuses to start when verification is on and a required value is missing or wrong. The error names the setting and not its value. The issuer and the keys address must use https (http is accepted only for a loopback host).

### Which paths

With the default, `/ui/*` (static files included) and `/oauth/authorize` need an assertion. Add `/api/*` only when an Access application covers them, and add that application's AUD tag. A client on those paths then needs a proxy credential as described in [CLI and MCP clients behind a proxy](#cli-and-mcp-clients-behind-a-proxy). `/oauth/callback/*` and `/public/media/*` bypass Access, so never list them.

Every request to a listed path needs the header, also one that comes from the machine itself. After you turn this on, `http://127.0.0.1:8080/ui/` no longer works: use the public address.

### What is refused

A request with no assertion, or with one that does not verify (signature, RS256 only, issuer, audience, expiry and start time), gets `403` before Ahem reads a password or an API key and before it spends a rate limit. `/ui/*` and `/oauth/authorize` answer with an error page, which has no styling because the style sheet is protected too. Other paths answer with `application/problem+json`. The log says why, at most once a minute for each reason:

```text
Proxy assertion refused: the request reached the origin without a proxy assertion: check the Access application for this path (path /ui/login, key id '')
```

### Binding sign-in to the identity

Each user is bound to the e-mail address of their account: the address they were invited with, or `AHEM_ADMIN_EMAIL` for the bootstrap administrator. `AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL` takes the place of that address for the bootstrap administrator, for when the Access identity differs. So the Access allow list must hold the address of every invited user. At sign-in the assertion must carry the bound address (upper and lower case are the same). Any other identity, and a service token, is refused even with the right password, with the same message as a wrong password (or a wrong code at the second step). The identity of one user never signs in as another, also when that other account has no address. The audit log records `LOGIN_PROXY_MISMATCH` with both the account and the proxy identity, and the attempt does not count towards the lockout of the account. The check needs `paths` to cover `/ui/*`, and it runs at sign-in: a web session that already exists is not compared again. Use **Sign out everywhere** after you change the address.

Sign-in events name the proxy identity next to the client address, for example `password proxy=you@example.com`. An administrator with neither address is not bound, and without `AHEM_SECURITY_PROXY_ASSERTION_ADMIN_EMAIL` the server logs a warning at startup.

### Signing keys

Ahem downloads the public keys of your team domain at startup, when an assertion names a key it does not know, and when the cached keys are older than `keys-max-age`. Downloads are at least `min-refresh-interval` apart, and a failed one keeps the previous keys until they are `keys-hard-max-age` old. From then on the listed paths answer `503` and readiness is down until a download succeeds, so a key that Access withdrew cannot stay trusted while the downloads fail. Access rotates the signing key every 6 weeks and keeps the previous key valid for 7 days. Until the first download succeeds, the listed paths answer `503` with `Retry-After`, and the readiness check `Proxy assertion keys` is down. The server needs to reach the team domain on port 443.

Reference pages: [validate the Access token](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/validating-json/) and [application token](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/application-token/).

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

The clients never follow a redirect from the API, so the API key is not sent to another origin. When the answer is a redirect, an HTML page where data was expected, or a 401 or 403 that does not come from Ahem, they say that a proxy answered and what to configure. The page itself is not printed. `ahem ... --verbose` prints each request line, the names of the secret headers and the response status, with every value shown as `****`, and, for a failure the CLI did not expect, its stack trace.

Keep [Access managed OAuth](https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/managed-oauth/) off for the Ahem application: Ahem runs its own OAuth server.

Reference pages: [service tokens](https://developers.cloudflare.com/cloudflare-one/access-controls/service-credentials/service-tokens/), [connect through Access with a CLI](https://developers.cloudflare.com/cloudflare-one/tutorials/cli/), [authenticate agents and command line clients](https://developers.cloudflare.com/cloudflare-one/access-controls/authenticate-agents/).
