---
title: MCP
description: Connect an agent to Ahem through the Model Context Protocol.
---

`ahem-mcp` is a Model Context Protocol server over Streamable HTTP. It gives an agent tools to prepare and schedule publications through the REST API of your Ahem server.

## TL;DR

1. [Run `ahem-mcp`](/docs/self-hosting/#run-the-mcp-server) next to your server.
2. Add it to your client: `claude mcp add --transport http ahem http://localhost:8081/mcp`.
3. Run `/mcp`, choose `ahem`, authenticate, and choose `editor` or `reader` on the consent page.
4. For a client without OAuth, create an `editor` [API key](#connect-with-an-api-key) and send it as a header.
5. Approve in the web UI or the CLI: the agent cannot, unless you turn [approval](#approval) on.

It is a separate process because its MCP library needs a JSON library (Jackson) that the Ahem server cannot have on its classpath. It holds no data and no credential of its own: each request carries the client's `Authorization` header, which is passed on to the server.

## Run it

The image `ghcr.io/omatheusmesmo/ahem-mcp` is published for `linux/amd64` and `linux/arm64` with the tag `0.1.0` for the release and `dev` for the rolling build of `main`, releases carry a native binary archive, and the Compose file has an `ahem-mcp` service under the `mcp` profile. [Run the MCP server](/docs/self-hosting/#run-the-mcp-server) covers all three. To build it from a checkout with JDK 25 instead:

```shell
./mvnw -B package -DskipTests -pl ahem-mcp -am
AHEM_MCP_SERVER_URL=https://ahem.example.com \
QUARKUS_HTTP_HOST=127.0.0.1 \
  java -jar ahem-mcp/target/quarkus-app/quarkus-run.jar
```

With `-Dnative` the same build makes a native executable in `ahem-mcp/target/`.

| Variable | Default | Meaning |
|---|---|---|
| `AHEM_MCP_SERVER_URL` | `http://localhost:8080` | The Ahem server, announced to OAuth clients as the authorization server |
| `AHEM_MCP_API_URL` | `AHEM_MCP_SERVER_URL` | The address `ahem-mcp` calls, when it is not the announced one |
| `AHEM_MCP_HTTP_PORT` | `8081` | Port of the MCP endpoint, at `/mcp` |
| `AHEM_MCP_ALLOW_APPROVAL` | `false` | Offer the approval tool and `approve` on `schedule_publication` |
| `AHEM_MCP_PUBLIC_BASE_URL` | from the request | URL announced to OAuth clients |
| `QUARKUS_HTTP_HOST` | all interfaces | Address to listen on |

The endpoint speaks plain HTTP and takes a bearer credential. Keep it on `127.0.0.1` for a client on the same machine, or put TLS in front of it. A server behind an identity-aware proxy also needs `AHEM_PROXY_HEADERS` and the related variables: see [CLI and MCP clients behind a proxy](/docs/self-hosting/public-access/#cli-and-mcp-clients-behind-a-proxy).

## Connect with OAuth

This is the first way to connect a client that supports it: you sign in from the browser and no key is copied into a configuration file.

1. Add the server without a header:

   ```shell
   claude mcp add --transport http ahem http://localhost:8081/mcp
   ```

2. Run `/mcp`, choose `ahem` and authenticate. The browser opens the Ahem consent page.
3. Choose `editor` or `reader`, then **Authorize**.

Grant `approver` only if you turned [MCP approval](#approval) on. Select it on the consent page: it is never preselected. With an authenticator app, the page may first show **Verify with your authenticator and continue**. Nothing is granted yet: verify, and back on the consent page select `approver` again and choose **Authorize**.

`ahem-mcp` accepts OAuth access tokens of the Ahem server and publishes `/.well-known/oauth-protected-resource`, which names `AHEM_MCP_SERVER_URL` as the authorization server.

A client registers where the sign-in returns to (its redirect URI). The server accepts:

- any `https://` address, which must be the same at sign-in as at registration;
- `http://localhost`, `http://127.0.0.1` or `http://[::1]`, for a client on your own computer. The port may differ at sign-in, but the host and the path must be the ones registered: `localhost` does not stand for `127.0.0.1`.

Anything else is refused, as is a URI with a fragment or a user name. Claude Code uses `http://localhost:PORT/callback`.

### The two addresses

| Variable | Who uses it | Value |
|---|---|---|
| `AHEM_MCP_SERVER_URL` | The client and your browser, to sign in | The public address of Ahem, the same as the server's `AHEM_PUBLIC_BASE_URL` |
| `AHEM_MCP_API_URL` | `ahem-mcp`, to call the API | Any address of Ahem that `ahem-mcp` can reach. Unset, it is `AHEM_MCP_SERVER_URL` |

In the Compose file both are set for you: `ahem-mcp` calls `http://ahem:8080` and announces `AHEM_PUBLIC_BASE_URL`. Client registration must be on (`AHEM_OAUTH_SERVER_REGISTRATION_ENABLED`, the default). `ahem-mcp` logs a warning at startup when the announced address is not `https` or has a host name with no dot, such as `http://ahem:8080`. It starts anyway, so a local setup on `http://localhost:8080` shows that warning too.

## Connect with an API key

Use a key for a client without OAuth, or for an agent that runs unattended. Make a key for the agent alone, with the `editor` role at most and an expiry:

```shell
ahem keys create --name agent --roles editor --expires-at 2027-06-30T00:00:00Z
```

The secret is shown once. An `editor` key cannot approve, publish or retry, whatever the agent tries. `reader` is enough for an agent that only reports.

### Client configuration

`ahem mcp config` prints these for your setup, with a placeholder where the key goes. Pass `--url` when the endpoint is not `http://localhost:8081/mcp`.

#### Claude Code

```shell
claude mcp add --transport http ahem http://localhost:8081/mcp \
  --header "Authorization: Bearer ahm_..."
```

Run `/mcp` in a session to check the connection. The default scope keeps the key in your own Claude Code settings. Do not put a literal key in a project `.mcp.json`: that file is meant to be committed, and it can read `${VARIABLE}` from the environment instead.

#### Claude Desktop

The configuration file of Claude Desktop starts local processes, so a small bridge is needed. This one uses the third party package [`mcp-remote`](https://github.com/geelen/mcp-remote) through `npx`. Add to `claude_desktop_config.json`:

```json
{
  "mcpServers": {
    "ahem": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "http://localhost:8081/mcp", "--header", "Authorization:${AHEM_AUTH_HEADER}"],
      "env": { "AHEM_AUTH_HEADER": "Bearer ahm_..." }
    }
  }
}
```

For a URL that is plain HTTP on another host, `mcp-remote` also wants its `--allow-http` argument. Use HTTPS instead where you can. Custom connectors in Claude connect from Anthropic's cloud, so they cannot reach an endpoint on your own network.

#### Any Streamable HTTP client

```json
{
  "mcpServers": {
    "ahem": {
      "type": "http",
      "url": "http://localhost:8081/mcp",
      "headers": { "Authorization": "Bearer ahm_..." }
    }
  }
}
```

The names of these fields vary between clients. The endpoint URL and the header are what matters.

## Tools

| Tool | What it does |
|---|---|
| `whoami` | The user the credential belongs to, its roles and ceiling. Read only |
| `list_accounts` | Accounts, token health and quota |
| `list_series` | Series |
| `create_series` | New series, with optional [quiet weekdays](/docs/calendar-rules/#keep-a-weekday-free). Needs `editor` |
| `update_series` | Replace the quiet weekdays of a series. Needs `editor` |
| `shift_series` | [Move a whole series](#move-a-whole-series) by days, preview first. Needs `editor` |
| `list_publications` | Publications with filters |
| `get_publication` | One publication in full, with its confirmation hash |
| `review_publications` | [Many publications in full](#review-a-series), each with its confirmation hash, at most 20 per page |
| `get_calendar` | Calendar of a series with findings |
| `validate_calendar` | Calendar findings only |
| `get_agenda` | Agenda with open manual tasks |
| `get_metrics` | Metrics of a series or a publication |
| `list_manual_tasks` | Manual tasks |
| `list_audit_events` | Audit log, `admin` only |
| `get_lockdown_status` | Whether a lock down is active. Read only |
| `preview_composition` | What [composing a post once](/docs/compose-once/#mcp) for several accounts would produce, with findings. Writes nothing, needs `editor` |
| `compose_post` | Save a composition and create or update one draft per account. Never schedules, approves or publishes |
| `scan_kit` | Read a kit folder on the machine of `ahem-mcp` |
| `import_kit` | Import a kit folder read on the server, under its kits root, not on the agent's machine |
| `request_media_upload` | [Upload](#upload-media) one file from the agent's machine. Needs `editor` |
| `create_publication` | New draft or scheduled publication, in any format, `LINKEDIN_POST` with `altText` on each media entry included |
| `update_publication` | Change a draft or scheduled publication |
| `schedule_publication` | Set date and time. Never approves, unless [approval](#approval) is enabled and asked for |
| `apply_calendar` | Default slots for unscheduled drafts |
| `cancel_publication` | Cancel |
| `unapprove_publication` | Take back an approval, which returns the publication to `SCHEDULED`. Needs `approver` |
| `approve_publication` | Approve, only when approval is enabled |

There is one resource, `ahem://rules/calendar`: default lead time, time slots, rule severities, daily caps and the text and media limits of each network. No tool publishes immediately. To retry a failed publication, use the CLI (`ahem pub retry <id>`): MCP has no tool for it.

### Review a series

`review_publications` with `series` returns, for each publication of the series, what `get_publication` returns: the full text, the media with their roles, the schedule, the steps and the `confirmationHash`. It takes the other filters of `list_publications` too. A page holds at most 20 publications, newest first, and `nextCursor` gives the next one. It approves nothing. Approval stays one call per publication, with the hash of the version you saw, and that hash can come from this tool or from `get_publication`.

### Move a whole series

`shift_series` follows the [rules of a shift](/docs/calendar-rules/#move-a-whole-series). Called with `series`, `from`
and `byDays` it changes nothing and returns the plan with its `confirmationHash`. After you confirm the plan, the agent
calls it again with `apply: true` and that hash. `keepApproved: true` keeps approved publications approved only with
[approval](#approval) enabled and an `approver` key. Otherwise they are left `SCHEDULED`, which takes their approval
back: like `unapprove_publication`, that needs an `approver` key, and with another key a shift that holds an approved
publication is refused.

### Upload media

An agent can send an image, a video or a PDF from its own machine, with no CLI session.

1. `request_media_upload` with the `filename`, the `sizeBytes` and the `sha256` of the file. When the answer says `alreadyStored: true`, skip step 2 and use `asset.id`.
2. Send the raw bytes with one `PUT` to `uploadUrl` before `expiresAt`:

   ```shell
   curl -fsS -T teaser.mp4 -H 'Content-Type: application/octet-stream' '<uploadUrl>'
   ```

   `-T` sends the file with `PUT` and reads it from disk as it goes, so a large video is never held in memory.

3. Use the `id` of the answer as `mediaAssetId` in `create_publication`.

Limits:

- The credential needs the `editor` role. Uploading publishes nothing.
- The URL needs no key: whoever holds it can send that one file, so treat it as a credential. It works only for the size and SHA-256 you gave, and for 15 minutes by default (`AHEM_MEDIA_UPLOAD_TICKET_TTL`).
- The largest file is the largest upload the server accepts (2 GB), further bounded by the media limit of the user and by any proxy body limit in front of Ahem.
- The URL starts with `AHEM_PUBLIC_BASE_URL`, so the agent has to reach that address. See [Public access](/docs/self-hosting/public-access/#uploads).

### Media roles

Each entry of `media` in the items of `create_publication` and `update_publication` has a `mediaAssetId`, a `position` and a `role`. The role is required:

| Role | What it is for |
|---|---|
| `PRIMARY` | The content to publish: the images, the video or the PDF |
| `THUMBNAIL` | The cover image of a YouTube video or Short, or of an Instagram Reel. PNG or JPEG, at most one per item. Do not use it for other formats |

## Approval

With `AHEM_MCP_ALLOW_APPROVAL=false`, the default, `approve_publication` is not offered and you approve in the web UI or the CLI. `schedule_publication` has no `approve` argument then and never approves, also when the key has the `approver` role. A call that sends `approve: true` anyway is refused and nothing is scheduled.

When you set it to `true`, approval takes two steps. The agent calls `get_publication`, shows you the preview and gets your explicit yes. Then it calls `approve_publication` with the `confirmationHash` of what you saw. A publication that changed in between has a different hash and is refused. The key also needs the `approver` role. The hash shows that the content did not change. It cannot prove that a person read it, so leave approval off unless you trust the client to ask you.

With the option on, `schedule_publication` can also approve in the same step (`approve: true` with the `confirmationHash`), so an approver does not need a second call. The agent shows you the preview together with the new date and time, and you confirm both. The hash covers the publication as it was when you saw it (content, status, current time and version), so anything changed since then is refused. The new time is not part of the hash, because it does not exist yet when the preview is read: it is an argument of the call, which the agent must tell you and which your client can show before running the tool. Without the `approver` role, or with a stale or missing hash, nothing is scheduled. Calendar rule errors stop the whole operation. There is no `force` here: overriding them takes `approve_publication` or another interface.

The same call moves a publication that is already approved:

1. Ask the agent to read the publication with `get_publication`.
2. Check the preview and the new date and time, then confirm.
3. The agent calls `schedule_publication` with the new time, `approve: true` and the `confirmationHash`.

The publication stays `APPROVED` at the new time. A refusal leaves it approved at its old time.

`unapprove_publication` only takes the approval back, so the publication waits in `SCHEDULED` and is not sent. It needs the `approver` role and works with approval on or off.
