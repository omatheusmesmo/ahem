---
title: Getting started
description: First steps with Ahem.
---

This page goes from a fresh checkout to one approved publication. Each step links to the page with the details.

## TL;DR

1. On Linux, run `curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash` ([read the script](https://github.com/omatheusmesmo/ahem/blob/main/deploy/install.sh) first).
2. Start the stack with the commands the installer prints.
3. Open `http://localhost:8080/ui/` and sign in with your administrator user name and password. A second factor is required by default.
4. Follow the page of your [network](/docs/networks/) and save its client id and secret on the **Accounts** page.
5. Choose **New post**, create it, write the text, tick the account and choose **Create drafts**.
6. Open the publication, set the time under **Reschedule** and choose **Schedule and approve**.

## 1. Start the server

On Linux with Docker Compose v2, `curl` and `openssl`, one command installs the stack into `~/ahem`:

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash
```

It asks for the administrator password, generates the other secrets into `~/ahem/.env` and prints the commands that start the stack. [One-command install](/docs/self-hosting/#one-command-install) says what it does: read [the script](https://github.com/omatheusmesmo/ahem/blob/main/deploy/install.sh) before you pipe it into a shell. Then continue with step 2.

To do it by hand instead, from a checkout of the repository:

```shell
cp deploy/.env.example deploy/.env
```

Fill in the secrets as described in [Self-hosting](/docs/self-hosting/#step-1-copy-the-environment-file), then start the stack:

```shell
docker compose -f deploy/compose.yaml up -d
```

Both ways run the release `0.1.0`. To run the rolling build of `main` instead, set `AHEM_IMAGE=ghcr.io/omatheusmesmo/ahem:dev` in `.env`.

## 2. Sign in

Open `http://localhost:8080/ui/` and sign in with `AHEM_ADMIN_USERNAME` and the administrator password (the one you chose in the installer, or the one whose hash you put in `AHEM_ADMIN_PASSWORD_HASH`). A second factor (TOTP) is required by default. The [Web UI](/docs/web-ui/) page shows what you can do there.

## 3. Connect a network

Each network needs your own developer app: follow its page under [Networks](/docs/networks/) and save its client id and secret on the **Accounts** page of the web UI.

## 4. Publish your first post from the browser

After connecting an account:

1. Choose **Write your first post** on the dashboard, or **New post** in the navigation.
2. Give it a title and create it in a new series.
3. On the composer, write the text, tick the account and choose **Create drafts**.
4. Open the publication from the result.
5. Set the date and time under **Reschedule**.
6. Choose **Schedule and approve**. The server publishes it at that time.

To send it at once, choose **Publish now** on the draft instead.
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
