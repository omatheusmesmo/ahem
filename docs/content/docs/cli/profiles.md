---
title: Profiles and whoami
description: Keep one profile per account, and check which account a key belongs to.
---

## Get a key

## TL;DR

1. Save the API key in a file only you can read, such as `~/.config/ahem/me.key`.
2. Run `ahem config profile set me --server https://ahem.example.com --api-key-file ~/.config/ahem/me.key`.
3. Run `ahem whoami --profile me` to see who the key belongs to.
4. Add `--profile me` to a command, or set `AHEM_PROFILE=me`.

Every user creates API keys under their own account, and a key is shown only when it is created. Put it in an environment variable or in a file that only you can read:

```bash
umask 077
read -rs key && printf '%s\n' "$key" > ~/.config/ahem/me.key && unset key
```

## Configure a profile

A profile is a server and a reference to an API key. It never holds the key.

```bash
ahem config profile set me --server https://ahem.example.com --api-key-file ~/.config/ahem/me.key
ahem config profile set ci --server https://ahem.example.com --api-key-env AHEM_CI_KEY
ahem whoami --profile me
```

`--api-key-env NAME` also reads the file named by `NAME_FILE`, which wins over `NAME`. Select a profile with `--profile` or the `AHEM_PROFILE` environment variable.

What a command uses, first match first:

1. The `--server` and `--api-key` flags.
2. The selected profile. It never falls back to another account: a missing variable or file is an error.
3. Without a profile: `AHEM_SERVER` and `AHEM_API_KEY`, then the configuration file written by `ahem auth`.

`ahem auth set`, `login`, `logout` and `clear` change the default account only and refuse to run with a profile selected. So do the commands about this computer (`ahem version`, `ahem config` and `ahem skill`), which refuse `--profile`. The `proxy` section of the configuration file is sent with a profile only when the profile's server has the same origin as the configured server. `AHEM_PROXY_*` environment variables apply to every profile.

Profiles live in `profiles.json` next to the configuration file (`ahem config path`), with mode `0600`. The CLI refuses the file when other users can read or write it. On a file system without POSIX permissions it warns, and you have to restrict access yourself.

## Commands

`ahem whoami` prints the user, the instance role, the role ceiling, the roles of the credential, the server and the profile.

```text
Usage: ahem whoami [options]

      --profile=<profile>  Named profile to act as (env AHEM_PROFILE), see config profile
  -h, --help               Display this help and exit
```

```text
Usage: ahem config profile [-h] [COMMAND]

profile commands:
    set     Create or replace a profile from --server and a reference to its API key
    list    List the profiles; no key is read or printed
    remove  Remove a profile; its API key file or variable is left alone
```

```text
Usage: ahem config profile set [options] [<name>]

      --server=<server>             Base URL of the Ahem server
      --api-key-env=<api-key-env>   Name of the environment variable that holds the API key (NAME_FILE works too)
      --api-key-file=<api-key-file> File that holds the API key
  <name>                            Profile name
```

```text
Usage: ahem config profile list [options]
Usage: ahem config profile remove [options] [<name>]
```

Every command also takes the global options (`--output`, `--pretty`, `--no-color`, `--verbose`).
