---
title: Users and your network apps
description: Administer users and invitations, and manage your own developer apps, from the CLI.
---

## Instance administrators

These commands need a credential of an instance administrator.

```bash
ahem admin invitations create --email friend@example.com --role editor
ahem admin invitations list
ahem admin invitations revoke <invitation-id>
ahem admin users list
ahem admin users disable <user-id>
ahem admin users enable <user-id>
```

`invitations create` prints the invitation link. It is shown only there, so send it to the person right away.

## Your own developer apps

Every user manages their own apps. The client secret is read from a file, from a prompt on a terminal, or from the first line of standard input. It is never an argument and never printed.

```bash
ahem me network-apps set x --client-id <client-id> --client-secret-file ~/x-secret
ahem me network-apps list
ahem me network-apps remove x
```

## Second factor

Creating and revoking invitations, disabling and enabling users, and changing developer apps ask for an authenticator code when the owner of the key has one. Type it at the prompt, or pass `--totp` when there is no terminal.

## Commands

Every command also takes the global options (`--server`, `--api-key`, `--profile`, `--output`, `--pretty`, `--no-color`, `--verbose`) and `-h, --help`.

```text
ahem admin                                   users, invitations, hash-password
ahem admin users                             list, disable, enable
ahem admin users list      [--page] [--size]
ahem admin users disable   [--totp] [<id>]
ahem admin users enable    [--totp] [<id>]
ahem admin invitations                       create, list, revoke
ahem admin invitations create  --email=<email> --role=<role> [--totp]
ahem admin invitations list    [--page] [--size]
ahem admin invitations revoke  [--totp] [<id>]
ahem me                                      network-apps
ahem me network-apps                         list, set, remove
ahem me network-apps list
ahem me network-apps set      --client-id=<client-id> [--client-secret-file=<file>] [--totp] [<network>]
ahem me network-apps remove   [--totp] [<network>]
```
