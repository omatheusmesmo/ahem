---
title: Getting started
description: First steps with Ahem.
---

This page goes from a fresh checkout to one approved publication. Each step links to the page with the details.

## 1. Start the server

You need Docker with Docker Compose and a checkout of the repository.

```shell
cp deploy/.env.example deploy/.env
```

Fill in the secrets as described in [Self-hosting](/docs/self-hosting/#step-1-copy-the-environment-file), then start the stack:

```shell
docker compose -f deploy/compose.yaml up -d
```

No release exists yet: until `0.1.0` is published, the stack runs the `dev` image, the rolling build of `main`.

## 2. Sign in

Open `http://localhost:8080/ui/` and sign in with `AHEM_ADMIN_USERNAME` and the password whose hash you put in `AHEM_ADMIN_PASSWORD_HASH`. A second factor (TOTP) is required by default. The [Web UI](/docs/web-ui/) page shows what you can do there.

## 3. Connect a network

Each network needs your own developer app: follow its page under [Networks](/docs/networks/), set the `AHEM_NETWORKS_<NETWORK>_*` variables in `deploy/.env` and start the stack again.

## 4. Publish your first post from the browser

After connecting an account, choose **Write your first post** on the dashboard, or **New post** in the
navigation. Give it a title and create it in a new series. On the composer, write the text, tick the
account and choose **Create drafts**. Open the publication from the result, set the date and time under
**Reschedule** and choose **Schedule and approve**. The server publishes it
at that time. To send it at once, choose **Publish now** on the draft instead.
[Write a new post](/docs/web-ui/#write-a-new-post) has the details.

## 5. Publish through the CLI

[Get the ahem CLI](/docs/self-hosting/#get-the-ahem-cli), then store the server address and an API key. The first key is the one in `AHEM_BOOTSTRAP_API_KEY`. `ahem auth set` reads it from standard input:

```shell
ahem auth set --server http://localhost:8080
```

Connect the account, look up its id and create a draft. This example posts to X:

```shell
ahem accounts connect x
ahem accounts list
ahem pub create --account <account-id> --format X_THREAD --text-file post.txt
```

Nothing goes out before you schedule it and approve it:

```shell
ahem pub schedule <publication-id> --at <date>T10:00 --zone <iana-zone>
ahem pub approve <publication-id>
```

With an `approver` key, `ahem pub schedule <publication-id> --at <date>T10:00 --approve` does both after
you confirm.

The server publishes it at the scheduled time. To bring a whole series from folders on disk, see [Kit format](/docs/kit-format/).

## Use Ahem from an agent

An agent can prepare and schedule publications, and you approve them. There are two ways to connect one, and both work with an `editor` key:

- **CLI:** [install `ahem`](/docs/cli/), then run `ahem skill install` to give the agent its instructions.
- **MCP:** [run `ahem-mcp`](/docs/mcp/) and add it to your MCP client.
