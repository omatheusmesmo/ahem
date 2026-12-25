---
title: CLI
description: Install, configure and use the ahem command line client.
---

`ahem` is a native command line client for the REST API of an Ahem server. It runs on Linux, on amd64 and arm64.

## TL;DR

1. Install the `dev` build (there is no release yet): `curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install-cli.sh | bash -s -- dev`.
2. Run `ahem config set server https://ahem.example.com` with your own address.
3. Run `ahem auth login --role editor`, or `ahem auth set` to store an API key. To approve from the CLI, [sign in as approver](#sign-in-as-approver).
4. Run `ahem auth check`.
5. Run `ahem --help` to list the commands.
6. For an agent, run `ahem skill install`.

## Install

One command downloads the archive for your architecture, checks its SHA-256 and puts `ahem` in `~/.local/bin`:

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install-cli.sh | bash
```

It installs the latest release. Until `0.1.0` is published there is none, so ask for the rolling `dev` pre-release, built from every push to `main`:

```shell
curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install-cli.sh | bash -s -- dev
```

A version number in place of `dev` installs that release, and `INSTALL_DIR` changes the directory. The script needs `curl`, `python3` and `sha256sum`. Read [`deploy/install-cli.sh`](https://github.com/omatheusmesmo/ahem/blob/main/deploy/install-cli.sh) before piping it into a shell, as with any script from the network.

To do the same by hand: each release has `ahem-cli-<version>-linux-<arch>.tar.gz` with a `.sha256` file next to it. Download both from the [releases page](https://github.com/omatheusmesmo/ahem/releases), check the archive and put the binary on your `PATH`:

```shell
sha256sum -c ahem-cli-<version>-linux-<arch>.tar.gz.sha256
tar -xzf ahem-cli-<version>-linux-<arch>.tar.gz ahem
install -m 0755 ahem ~/.local/bin/ahem
ahem version --verbose
```

## Configure

Point the CLI at your server, then give it a credential:

```shell
ahem config set server https://ahem.example.com
ahem auth login --role editor
ahem auth check
```

`ahem auth login` signs in through the browser with OAuth. With an API key instead, run `ahem auth set` and paste the key when it waits for input, so that it stays out of the shell history. `AHEM_SERVER` and `AHEM_API_KEY` override the stored values. The key or token is kept in the configuration file (`ahem config path` prints where), readable only by you.

Commands that use an OAuth session can run at the same time, for example from an agent or a shell loop with `&`. The server accepts each refresh token only once, so the CLI serialises its token refresh with a lock file next to the configuration file (`config.json.lock`).

The consent page in the browser decides the role, and it can grant another one than `--role` asked for. The command prints the granted `role`, and warns on standard error when it is not the one you asked for.

`ahem config set` accepts `server`, `output` (`json` or `table`), `pretty`, `no-color` and `default-series`. A server behind an identity-aware proxy needs extra headers: see [CLI and MCP clients behind a proxy](/docs/self-hosting/public-access/#cli-and-mcp-clients-behind-a-proxy).

To act as more than one user from the same computer, or to see whom a key belongs to, see [Profiles and whoami](/docs/cli/profiles/).

### Sign in from another device

**TL;DR:** run `ahem auth login --device`, open the address it prints on your phone, type the code, and choose **Authorize**.

Use this when the machine that runs the CLI has no browser, or when you are away from it: an agent can start the sign-in there and you confirm it from anywhere.

1. On the machine that needs the session, run `ahem auth login --device --role editor`. It prints an address, such as `https://ahem.example.com/ui/device`, and a code, such as `BCDF-GHJK`. Then it waits.
2. On any device, open the address. Sign in to Ahem as you always do (password and second factor, or passkey).
3. Type the code. Capital letters and the dash do not matter.
4. Check that the code is the one the program shows, choose the role and choose **Authorize**, or choose **Deny**.
5. The command notices within a few seconds, stores the session and prints the granted `role`.

The code works once and expires after ten minutes: run the command again for a new one. For `approver`, the page asks for your authenticator first and grants nothing yet. After you verify, type the code again, select `approver` and choose **Authorize**. Ctrl-C while the command waits stores nothing.

**Only type a code that you caused yourself.** Someone who sends you a code and asks you to enter it wants access to your account.

With JSON output, standard output carries two lines: first `userCode`, `verificationUri` and `expiresIn`, then, after the approval, the same result as any sign-in. A denied or expired sign-in exits with code 3. A server older than this feature is reported as not offering device sign-in.

### Sign in as approver

Approving, publishing now and retrying need the `approver` role, and your user must have it.

1. Run `ahem auth login --role approver`. The browser opens the consent page.
2. Select `approver`. It is never preselected.
3. Choose **Authorize**.

If you use an authenticator app and have not verified in the last few minutes (15 by default), the page asks for that first and grants nothing yet:

1. Choose **Verify with your authenticator and continue**, and verify.
2. You return to the consent page. Select `approver` and choose **Authorize**.

To grant a lower role instead, choose **Choose another role**. The command prints the granted `role`: check that it says `approver`.

## Help

`ahem --help` lists the commands. `--help` or `-h` after a group or a command (`ahem pub --help`, `ahem pub create --help`) prints its description, options and arguments, and exits 0. `ahem --version` prints the same as `ahem version`.

## Output and exit codes

The output is JSON unless you ask for `--output table`. Errors go to standard error with `status`, `title`, `detail` and `instance`. Exit codes: 0 success, 1 failure, 2 usage error, 3 authentication or authorization, 4 server unreachable, 5 a composition blocked by an `ERROR` finding.

A request refused by a rate limit (HTTP 429) exits 1. When the answer has a `Retry-After` header, the error also has `retryAfterSeconds`, the number of seconds to wait. When the refusal comes from a proxy or firewall in front of the server, the title is `Rate limited in front of Ahem`; an Ahem rate limit keeps its own title and detail. The CLI does not repeat the request.

## Commands

Every command that calls the server takes `--server`, `--api-key`, `--profile`, `--output`, `--pretty`, `--no-color` and `-v` (`--verbose`). A test checks this table against the command tree of the CLI.

| Command | What it does |
|---|---|
| `ahem version` | CLI version |
| `ahem info` | Server name, version and build time |
| `ahem whoami` | The user the credential belongs to and what it may do |
| `ahem auth login` | Sign in with OAuth, in a browser or from another device (`--role`, `--no-browser`, `--device`) |
| `ahem auth logout` | Revoke the OAuth session |
| `ahem auth set` | Store the server and an API key |
| `ahem auth check` | Check that the server accepts the credential |
| `ahem auth clear` | Remove the configuration file |
| `ahem config path` | Where the configuration file is |
| `ahem config show` | Stored settings, without secrets |
| `ahem config get` | One setting |
| `ahem config set` | Change one setting |
| `ahem config unset` | Remove one setting |
| `ahem config profile set` | Create or replace a profile (`--server`, `--api-key-env`, `--api-key-file`) |
| `ahem config profile list` | List the profiles |
| `ahem config profile remove` | Remove a profile |
| `ahem accounts list` | Connected accounts |
| `ahem accounts get` | One account |
| `ahem accounts health` | Token expiry and health |
| `ahem accounts connect` | Connect an account (`--timeout`) |
| `ahem accounts connect-token` | Connect an account with a token generated at the network (`--token-file`, `--totp`; without `--token-file` it is read from standard input) |
| `ahem accounts remove` | Disconnect an account (`--totp`) |
| `ahem media upload` | Upload files |
| `ahem media list` | Uploaded media (`--page`, `--size`) |
| `ahem media get` | One media asset |
| `ahem series list` | Series (`--page`, `--size`) |
| `ahem series get` | One series |
| `ahem series create` | New series (`--title`, `--timezone`, `--quiet-weekday`, repeatable) |
| `ahem series update` | Replace the [quiet weekdays](/docs/calendar-rules/#keep-a-weekday-free) (`--quiet-weekday`, or `--no-quiet-weekdays`) |
| `ahem series shift` | [Move a whole series](/docs/calendar-rules/#move-a-whole-series) by days (`--from`, `--by`, `--keep-approved`, `--yes`, `--made-for-kids`) |
| `ahem kit scan` | Read a kit folder without changing anything |
| `ahem kit import` | Import a kit (`--start`, `--dry-run`, `--ai-generated`) |
| `ahem post compose` | [Compose once](/docs/compose-once/#command-line) and get one draft per account (`--title`, `--text`, `--text-file`, `--media`, `--to`, `--override`, `--schedule`, `--ai-generated`, `--file`, `--dry-run`, `--apply`, `--only-valid`) |
| `ahem post composition get` | The stored composition of a post |
| `ahem pub list` | Publications (`--status`, `--network`, `--series`, `--from`, `--to`, `--cursor`, `--size`, `--full`) |
| `ahem pub get` | One publication |
| `ahem pub create` | New draft (`--account`, `--format`, `--text-file`, `--title-file`, `--alt-text-file`, `--media`, `--ai-generated`) |
| `ahem pub set` | Set the AI-generated flag or the Made for Kids value (`--ai-generated`, `--made-for-kids`) |
| `ahem pub schedule` | Schedule (`--at`, `--zone`); with `--approve`, also approve (`--force`, `--yes`, `--made-for-kids`) and [move an approved publication](#move-an-approved-publication) |
| `ahem pub approve` | Approve publications (`--series`, `--from`, `--to`, `--force`, `--yes`, `--made-for-kids`, `--totp`) |
| `ahem pub unapprove` | Back to scheduled |
| `ahem pub cancel` | Cancel |
| `ahem pub retry` | [Queue a failed publication again](#retry-a-failed-publication) |
| `ahem pub publish-now` | Publish an approved publication now, once the [cancel window](/docs/self-hosting/#cancel-window) ends |
| `ahem calendar show` | Calendar of a series (`--from`, `--to`) |
| `ahem calendar validate` | Rule findings of a series |
| `ahem calendar apply-default-slots` | Default times for unscheduled drafts (`--start`) |
| `ahem rules` | Calendar rules and publishing limits that the server enforces |
| `ahem agenda` | Agenda of a series (`--markdown`, `--lang`, `--out`) |
| `ahem tasks list` | Manual tasks (`--status`, `--series`, `--page`, `--size`) |
| `ahem tasks done` | Close a task |
| `ahem tasks dismiss` | Dismiss a task |
| `ahem metrics show` | Metrics of a series |
| `ahem metrics csv` | Metrics as CSV (`--out`) |
| `ahem metrics collect` | Collect metrics of a publication now |
| `ahem metrics set` | Record metrics by hand |
| `ahem keys list` | Your API keys (`--page`, `--size`) |
| `ahem keys create` | New key (`--name`, `--roles`, `--expires-at`, `--totp`) |
| `ahem keys revoke` | Revoke a key (`--totp`) |
| `ahem audit` | Security audit events |
| `ahem lockdown` | Pause publishing and revoke sessions and grants (`--revoke-keys`, `--status`) |
| `ahem sessions list` | List the active web sessions (administrators, `--user-id`) |
| `ahem sessions revoke <session-id>` | Sign one web session out (`--totp`) |
| `ahem admin hash-password` | Hash an admin password, without a server (`--stdin`, `--min-length`, `--username`) |
| `ahem admin users list` | Users of the instance (`--page`, `--size`) |
| `ahem admin users disable` | Disable a user (`--totp`) |
| `ahem admin users enable` | Enable a user again (`--totp`) |
| `ahem admin users delete` | Delete a user and everything they own (`--yes`, `--totp`) |
| `ahem admin invitations create` | Invite a person (`--email`, `--role`, `--totp`) |
| `ahem admin invitations list` | Invitations and their state (`--page`, `--size`) |
| `ahem admin invitations revoke` | Revoke a pending invitation (`--totp`) |
| `ahem me network-apps list` | Your developer apps |
| `ahem me network-apps set` | Store a developer app (`--client-id`, `--client-secret-file`, `--totp`) |
| `ahem me network-apps remove` | Remove a developer app (`--totp`) |
| `ahem me settings show` | Your X budget and whether a webhook is set |
| `ahem me settings set` | Change them (`--x-monthly-budget`, `--no-x-budget`, `--webhook-url-file`, `--webhook-secret-file`, `--remove-webhook`, `--totp`) |
| `ahem skill install` | Install the agent skill (`--target`, `--scope`, `--dir`, `--force`) |
| `ahem skill show` | Print the skill (`--file`) |
| `ahem skill path` | Where it is installed |
| `ahem skill uninstall` | Remove it (`--force`) |
| `ahem mcp config` | Print MCP client configuration (`--client`, `--url`) |
| `ahem completion` | Shell completion script for bash or zsh |

`ahem pub list` and `ahem pub get` show the link of a published post in the `permalink` field, as
`ahem agenda` does. In the `pub list` table, `-` means there is no link yet.

To review a series, `ahem pub list --series <slug> --full` shows each publication with its full text, media
and steps, also with `--output table`. A page holds at most 20. Pass the `nextCursor` of the answer to
`--cursor` for the next one.

## Retry a failed publication

`ahem pub retry <publication-id>` queues a failed publication again. It needs the `approver` role, and nothing is retried unless a person asks for it. Publishing continues from the step that failed.

For an Instagram Reel that failed while Instagram was processing the video, the retry creates a new media container and Instagram downloads the video from Ahem again, because Instagram never finishes a failed one. Fix the cause first, for example a public address that Meta cannot reach. A Reel that Instagram refused as spam is not sent again. See [Retrying a failed Instagram post](/docs/networks/instagram/#retrying-a-failed-post).

## LinkedIn text and image posts

`ahem pub create --format LINKEDIN_POST` takes a text and no image, one image or several. Give one `--alt-text-file` for each `--media` file, in the same order, or a single one for a single image:

```shell
ahem pub create --account <account-id> --format LINKEDIN_POST --text-file post.txt \
  --media one.png,two.png --alt-text-file one.txt,two.txt
```

The limits are on the [LinkedIn](/docs/networks/linkedin/#text-and-image-posts) page.

## Users and roles

A key or a sign-in never does more than the role of the [user](/docs/self-hosting/users/) who owns it. `ahem keys` works on your own keys. The keys of the administrator need an `admin` key. Other users need a TOTP code to create or revoke a key. Instance administrators and each user's own apps and settings have their own commands: see [Users, network apps and settings](/docs/cli/administration/).

`ahem pub schedule` only schedules, whatever the role of the key. `--approve` also approves, needs the
`approver` role, and, like `ahem pub approve`, asks for confirmation on a terminal and needs `--yes`
without one.

`ahem pub approve` approves the version of each publication that its summary showed, and `ahem pub schedule
--approve` does the same. When a publication changed in between, for example because an agent edited it over
MCP, the server refuses with a conflict and approves nothing: run the command again and look at the new
summary. With `--series`, a publication that joined the series after the summary is refused the same way.

`ahem pub publish-now` takes a publication that is already approved. For a draft or a scheduled one, approve it
with `ahem pub approve` first. Both commands write one line on stderr after the output that says what happened
and how to stop it, so stdout stays machine readable.

### Move an approved publication

With the `approver` role, one command gives an approved publication a new time.

1. Run `ahem pub schedule <publication-id> --at 2027-01-12T09:00 --zone America/Sao_Paulo --approve`.
2. Read the summary: it shows the time the publication is approved for and the new time.
3. Answer the prompt. Without a terminal, pass `--yes`.

The publication stays `APPROVED`, now at the new time. When the server refuses, for example because of the
calendar rules or the daily limit, it stays approved at its old time. Without `--approve`, or without the
`approver` role, an approved publication is not moved.

## YouTube publications

When a publication to approve is for YouTube, `ahem pub approve` and `ahem pub schedule --approve` show
the [upload notice](/docs/networks/youtube/#tos-section-91-upload-certification) of the YouTube Terms of
Service before the confirmation, and the Made for Kids value of each YouTube publication
(`made-for-kids=true`, `false` or `unset`). Without a terminal, `--yes` is not enough: state the value with
`--made-for-kids`.

```shell
ahem pub approve <publication-id> --yes --made-for-kids false
```

To declare or change the value of a draft or scheduled publication, pass `true` or `false` to `ahem pub set`.
Only a YouTube publication takes it: the server refuses the value on any other format. `ahem pub get` and
`ahem pub list --full` show `madeForKids` for YouTube publications (`unset` in the table output when nobody
declared it).

```shell
ahem pub set <publication-id> --made-for-kids false
```

At approval the option only confirms the value that is stored: it never changes it, and nothing is approved when it
differs from one of the YouTube publications. Approve publications with different values separately. With
`unset`, a task reminds you after the upload to set the value in YouTube Studio.

When the server asks for a fresh authenticator code, `ahem pub approve`, `ahem accounts connect-token`, `ahem accounts remove`, `ahem keys create`, `ahem keys revoke` and `ahem sessions revoke` ask for it on a terminal. Without a terminal, pass `--totp`. A typed code stays out of the process list and the history files, and the interactive shell does not record a line that has `--totp`.

## Lock down

`ahem lockdown` needs an `admin` key, `ahem lockdown --status` any key of the administrator. A lock down pauses publishing and revokes every web session, OAuth grant and token, and pending invitation. API keys are kept unless you pass `--revoke-keys`, which revokes every key except the one making the call and cannot be undone.

```shell
ahem lockdown --status
ahem lockdown
ahem lockdown --revoke-keys
```

`--status` only reports whether a lock down is active. The CLI cannot lift one: only the web UI can. See [If you think you were compromised](/docs/self-hosting/compromised/).

## Agent skill

The CLI carries an [Agent Skill](https://agentskills.io) named `ahem` that teaches an agent the publishing workflow and what needs a human. [Read the whole skill](/docs/cli/agent-skill/). Installing it needs no network and no key.

```shell
ahem skill install
ahem skill install --scope project
ahem skill install --target agents
ahem skill install --dir ~/agents/skills
ahem skill path
```

| Options | Directory |
|---|---|
| none | `~/.claude/skills/ahem/`, the user skills of Claude Code |
| `--scope project` | `.claude/skills/ahem/` under the current directory |
| `--target agents` | `~/.agents/skills/ahem/`, the location other agents read |
| `--target agents --scope project` | `.agents/skills/ahem/` under the current directory |
| `--dir <directory>` | `<directory>/ahem/` |

**Update:** install again after upgrading the CLI. The output says which version replaced which. A file you edited, or one that `ahem` did not write, is left alone unless you pass `--force`. A symbolic link that leads out of the target is refused.

**Remove:** `ahem skill uninstall` with the same options. It deletes only the files it installed. Edited ones stay unless you pass `--force`.

An agent without a skill directory can be given the output of `ahem skill show`.

The skill is guidance, not a permission. Give an agent a key with the `editor` role, so that the server itself refuses approval.
