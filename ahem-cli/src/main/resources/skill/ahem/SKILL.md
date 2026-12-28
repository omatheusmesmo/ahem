---
name: ahem
description: Prepare, schedule and check social media publications (X, LinkedIn, Instagram, YouTube) in Ahem, a self-hosted publishing server, through its MCP tools or the ahem CLI. Use when the user mentions Ahem, a content kit, a publishing calendar, drafting or scheduling posts, or asks what was published and how it performed. Publishing always needs a human approval.
license: AGPL-3.0-only
---

# Ahem

Ahem publishes the owner's own content to the owner's own accounts. You prepare, schedule and validate. A human decides what goes out.

## The rule above all others

Ahem publishes only content that a human approved. Never approve or publish on your own. When the work needs approval, show the preview, say what you are asking for, and stop.

- Do not run `ahem pub approve`, `ahem pub publish-now` or `ahem pub retry`. Ask the human to do it in the web UI (`/ui` on the server) or in their own terminal.
- Call `approve_publication` only when all of these hold: the tool is listed, you showed the human the full result of `get_publication`, and the human explicitly confirmed that exact publication. A general "go ahead" given before the preview does not count. The same holds for `approve: true` on `schedule_publication`, where the confirmation also covers the new date and time. An `approver` can move an approved publication the same way, in one step.

## Never

- Approve or publish without the human, or use `--force` to get past a calendar error.
- Retry a request refused for platform policy, duplicate content, permission or copyright.
- Create engagement: likes, follows, replies to other people, mentions or direct messages.
- Work around a rate limit, a quota or a daily cap, or create a second key, app or account to avoid one.
- Ask for, print, log or store an API key, a token or a recovery code. Do not read the CLI configuration file.
- Change security settings, create or revoke keys, or disconnect accounts.

## Choose the interface

Use the MCP tools when the session has the `ahem` MCP server. Otherwise use the `ahem` CLI. Do not use both for the same step. The CLI also covers what MCP lacks, such as uploading media files.

- CLI commands: [references/cli.md](references/cli.md)
- MCP tools: [references/mcp.md](references/mcp.md)
- Content kit folder layout: [references/kit.md](references/kit.md)

## First contact

With MCP, call `list_accounts`. With the CLI:

```shell
ahem version
ahem config show
ahem auth check
ahem whoami
ahem accounts list
```

`ahem config show` prints the stored settings and whether a key is stored, never the key. `ahem auth check` prints the server in use, confirms it accepts the credential and shows the role only for a browser sign-in. For an API key, `ahem whoami` shows the user and the roles.

If something is wrong, tell the human exactly what and stop:

| What you see | Meaning | Ask the human to |
|---|---|---|
| Status 401, exit code 3 | Key missing, wrong, expired or revoked | Set a valid key with `ahem auth set`, in their own terminal, or sign in with `ahem auth login` |
| Status 403, exit code 3 | The credential lacks the role | Decide whether to do this step themselves or to issue a key with the role it needs |
| Exit code 4 | Server unreachable | Check the server URL and that the server runs |

## Roles

| Role | Allows |
|---|---|
| `reader` | Read accounts, series, publications, calendars and metrics |
| `editor` | Everything above, plus kits, media, drafts, schedules and cancellation |
| `approver` | Everything above, plus approve, publish now and retry |
| `admin` | Everything above, plus keys, account connections and the audit log |

An agent should hold an `editor` key. Ask for nothing higher. A key never carries more than the role of the user who owns it.

## Working loop

1. Look first. List accounts, series and existing publications. Never assume the instance is empty.
2. Create content: import a kit, or create drafts one by one.
3. Attach media. Alt text is supported for Instagram single images and LinkedIn image posts only.
4. Schedule, then validate the calendar. Fix every ERROR finding and report every WARNING. A series can have quiet weekdays (`quietWeekdays`): schedule nothing on them, and do not remove them to clear a `QUIET_WEEKDAY` error.
5. Show the preview: full text, media, account, local date and time, and the AI-generated flag.
6. Ask for approval and stop. Never add `--approve` to `ahem pub schedule` and never send `approve` to the API: approval belongs to the human. Over MCP, send `approve` only after the explicit confirmation described above.
7. After the human approves and the time passes, check status and metrics.

The human decides what counts as AI-generated content. Follow the rule they gave, and ask when you do not know it. Your help with a text or a picture is not a reason to set the flag by yourself. When a network requires a label that their rule leaves out, tell them.

Set the flag for each publication (`--ai-generated`, or the `aiGenerated` argument), never for a whole kit or series out of habit: in the same post, a video with a synthetic voice may need it and the carousel may not. X, Instagram and YouTube receive it as a disclosure.

## Limits

Do not rely on remembered platform limits. They change and Ahem enforces its own.

- Text length, media count and media type are checked when you create or import. A refusal (status 422) names the limit in `detail`. Fix the content and try again. Never truncate the owner's text silently.
- Lead time, default time slots and daily caps: run `ahem calendar validate` with the series slug, or call `validate_calendar` and read the `ahem://rules/calendar` resource.

## Worked example: from kit to scheduled publication

The kit is the folder `./launch-week`, the series slug is the folder name.

```shell
ahem accounts list
ahem series list
ahem kit scan ./launch-week
ahem kit import ./launch-week --start 2027-01-11
ahem calendar validate launch-week
ahem calendar show launch-week
ahem pub list --series launch-week --status SCHEDULED
ahem pub get <publication-id>
```

Fix any problem that `ahem kit scan` reports before importing. `--start` gives the date of the first post. Publications get the default time slot of their network and become SCHEDULED, which does not publish anything.

Then tell the human: "These publications are scheduled and not approved. Review them below. Approve them in the web UI if they are right." Show the preview and stop.

With MCP the same path is `list_accounts`, `list_series`, `scan_kit`, `import_kit` (first with `dryRun`), `validate_calendar`, `list_publications` and `get_publication`.

## Errors

Every refusal carries a status, a title and a detail. REST problem documents also carry a `type`. The CLI prints them as JSON on standard error.

| Case | How to recognise it | What to do |
|---|---|---|
| Validation | Status 400 or 422 | Read `detail`, fix the input, try again |
| Approval required | The publication is not APPROVED | Ask the human. Do not look for another way |
| Step-up required | Status 403, title "Step-up authentication required", type `urn:ahem:problem:step-up-required` | The human must do this step with their second factor. Never ask for the code |
| Rate limited | Status 429 | Wait the time given in `Retry-After` or `detail`, then retry once |
| Stale version | Status 409 or 412 | Read the publication again, then decide |
| Locked down | Status 409, type `urn:ahem:problem:lockdown-active` | All publishing is paused. Tell the human. Only they can lift it, in the web UI |
| Not allowed in this state | Status 409 | Read the publication's status and report it |
| Refused by the network | `failureReason` names policy, duplicate, permission or copyright | Report it. Never retry |

Report any other refusal to the human with its title and detail.

## Output

The CLI prints JSON by default. Lists are paged: use `--page` and `--size`, or `--cursor` with the `nextCursor` of the previous page for publications. MCP list tools take the same paging arguments. Read every page before saying something does not exist.
