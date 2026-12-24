---
title: If you were invited
description: Get a key, configure a CLI profile and connect an MCP client to an Ahem instance somebody else runs.
---

Ask the person who runs the instance for two addresses: the server, and the MCP server if they run one. The examples use `https://ahem.example.com` and `https://ahem.example.com/mcp`.

## TL;DR

1. Open the invitation link, choose a user name and a password, and enrol an authenticator app.
2. Run `ahem auth login --server https://ahem.example.com --role editor`.
3. Run `ahem keys create --name laptop --roles editor` and save the key in a file only you can read.
4. Run `ahem config profile set laptop --server https://ahem.example.com --api-key-file ~/.config/ahem/laptop.key`.
5. Point your MCP client at `https://ahem.example.com/mcp` and call the `whoami` tool.
6. [Connect your accounts](/docs/networks/invited-users/) to LinkedIn, X, YouTube or Instagram.

## Your account

Open the invitation link, choose a user name and a password, and enrol an authenticator app: the steps are in [Accept the invitation](/docs/networks/invited-users/#accept-the-invitation). What you do is limited by the role you were invited with: `reader`, `editor` (drafts and schedules) or `approver` (approves and publishes, and connects accounts). You see only your own accounts and content, and the other users, the administrator included, do not see them through the application. Whoever runs the server can read its database and files.

This page covers the key, the CLI and the MCP client. To connect LinkedIn, X, YouTube or Instagram, read [Connect your accounts as an invited user](/docs/networks/invited-users/).

## Get a key

Sign in from your computer through the browser, with at most your role, then create a key. Creating a key asks for your authenticator code.

```bash
ahem auth login --server https://ahem.example.com --role editor
ahem whoami
ahem keys create --name laptop --roles editor
```

The key is printed once, in the `key` field. Store it in a file only you can read, without it ever being part of a command line:

```bash
umask 077
read -rs key && printf '%s\n' "$key" > ~/.config/ahem/laptop.key && unset key
```

## Configure a profile

```bash
ahem config profile set laptop --server https://ahem.example.com --api-key-file ~/.config/ahem/laptop.key
ahem whoami --profile laptop
```

See [Profiles and whoami](../../cli/profiles/). Your own developer apps and settings are under [Users, network apps and settings](../../cli/administration/).

## Connect an MCP client

Point the client at the MCP address. A client that supports OAuth opens the browser to sign you in. Otherwise send the key as a bearer token, taken from an environment variable rather than written into the client's file. The exact file depends on the client, for example:

```json
{
  "mcpServers": {
    "ahem": {
      "type": "http",
      "url": "https://ahem.example.com/mcp",
      "headers": { "Authorization": "Bearer ${AHEM_API_KEY}" }
    }
  }
}
```

Call the `whoami` tool to check who the client acts as. The MCP server keeps nothing about you: every tool sends your token to Ahem, which answers only with what is yours. MCP approval stays off unless the administrator turns it on, and then needs the `approver` role.

`scan_kit` and `import_kit` read directories on the administrator's machine and are for the administrator. Check a kit on your own computer with `ahem kit scan <directory>`.
