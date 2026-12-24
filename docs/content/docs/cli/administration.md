---
title: Users, network apps and settings
description: Administer users and invitations, and manage your own developer apps and settings, from the CLI.
---

## Instance administrators

## TL;DR

1. To manage users, use a credential of an instance administrator.
2. Invite: `ahem admin invitations create --email friend@example.com --role editor`, and send the link right away.
3. List users with `ahem admin users list`; `disable`, `enable` or `delete` one by id.
4. Store your developer app: `ahem me network-apps set x --client-id <client-id> --client-secret-file ~/x-secret`.
5. Change your settings, for example `ahem me settings set --x-monthly-budget 10`.
6. When asked for an authenticator code, type it, or pass `--totp`.

These commands need a credential of an instance administrator.

```bash
ahem admin invitations create --email friend@example.com --role editor
ahem admin invitations list
ahem admin invitations revoke <invitation-id>
ahem admin users list
ahem admin users disable <user-id>
ahem admin users enable <user-id>
ahem admin users delete <user-id>
```

`users delete` removes a user and everything they own, for good: see [Delete](../../self-hosting/users/#delete) for what is removed. On a terminal it asks you to type the user name; a script passes `--yes`. It answers `"deleted":true` when done. Otherwise the deletion goes on in the background: `ahem admin users list` shows the user as `DELETING` until they are gone, and running `delete` again retries at once. You cannot delete your own user.

`invitations create` prints the invitation link. It is shown only there, so send it to the person right away.

## Your own developer apps

Every user manages their own apps. The client secret is read from a file, from a prompt on a terminal, or from the first line of standard input. It is never an argument and never printed.

```bash
ahem me network-apps set x --client-id <client-id> --client-secret-file ~/x-secret
ahem me network-apps list
ahem me network-apps remove x
```

## Your settings

Your X monthly budget and your notify webhook. The webhook address and secret are read from files and are never returned.

```bash
ahem me settings show
ahem me settings set --x-monthly-budget 10
ahem me settings set --webhook-url-file ~/webhook-url --webhook-secret-file ~/webhook-secret
ahem me settings set --remove-webhook
```

What you leave out is kept. The exception is a configured webhook: the server replaces the settings as a whole and never returns the address, so any change has to send it again (`--webhook-url-file`) or remove it (`--remove-webhook`).

## Second factor

Creating and revoking invitations, disabling, enabling and deleting users, and changing developer apps or settings ask for an authenticator code when the owner of the key has one. Type it at the prompt, or pass `--totp` when there is no terminal.

## Commands

Every command also takes the global options (`--server`, `--api-key`, `--profile`, `--output`, `--pretty`, `--no-color`, `--verbose`) and `-h, --help`.

```text
ahem admin                                   users, invitations, hash-password
ahem admin users                             list, disable, enable, delete
ahem admin users list      [--page] [--size]
ahem admin users disable   [--totp] [<id>]
ahem admin users enable    [--totp] [<id>]
ahem admin users delete    [--yes] [--totp] [<id>]
ahem admin invitations                       create, list, revoke
ahem admin invitations create  --email=<email> --role=<role> [--totp]
ahem admin invitations list    [--page] [--size]
ahem admin invitations revoke  [--totp] [<id>]
ahem me                                      network-apps, settings
ahem me network-apps                         list, set, remove
ahem me network-apps list
ahem me network-apps set      --client-id=<client-id> [--client-secret-file=<file>] [--totp] [<network>]
ahem me network-apps remove   [--totp] [<network>]
ahem me settings                             show, set
ahem me settings show
ahem me settings set          [--x-monthly-budget=<usd>] [--no-x-budget] [--webhook-url-file=<file>]
                              [--webhook-secret-file=<file>] [--remove-webhook] [--totp]
```
