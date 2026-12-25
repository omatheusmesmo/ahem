# MCP tools

Publications created or changed through these tools are not approved by doing so. The one exception is `schedule_publication` with `approve: true`, described under Approval.

## Read

| Tool | Use |
|---|---|
| `whoami` | The user your credential belongs to, its roles and ceiling |
| `list_accounts` | Accounts, token health and quota. Start here |
| `list_series` | Series and their slugs and time zones |
| `list_publications` | Filter by status, network, account, series and dates. Page with `cursor` |
| `get_publication` | Full text, media, steps, failure reason and confirmation hash |
| `review_publications` | The same for many publications, for example a series. At most 20 per page. Approval stays one call per publication |
| `get_calendar` | A series calendar by local day, with findings |
| `validate_calendar` | Calendar rule findings only |
| `get_agenda` | Agenda of a series with open manual tasks |
| `get_metrics` | Metrics of one series or one publication |
| `list_manual_tasks` | Follow-up tasks for a human |
| `preview_composition` | What composing a post once for several accounts would produce, with findings. Writes nothing. Needs the `editor` role |
| `get_lockdown_status` | Whether a lock down is pausing all publishing. You cannot enter or lift it |
| `list_audit_events` | Security audit log. Needs the `admin` role, which an agent should not have |

## Write

| Tool | Use |
|---|---|
| `scan_kit` | Read a kit folder on the machine that runs the MCP server |
| `import_kit` | Import a kit under the server's kits root. Run with `dryRun` first |
| `compose_post` | Save a composition (the post as UUID or `<series>/<post>`) and create or update one draft per account. An ERROR finding creates no drafts unless `onlyValid` is true; the composition stays saved. Never schedules, approves or publishes |
| `request_media_upload` | Prepare the upload of one local file. Give its name, size and SHA-256. Needs the `editor` role |
| `create_publication` | New draft or scheduled publication. Media is referenced by asset id. A `LINKEDIN_POST` image takes its `altText` on the media entry |
| `update_publication` | Change a draft or scheduled publication. Pass the current version |
| `schedule_publication` | Set the date and time. Never approves unless `approve` is sent (see Approval) |
| `apply_calendar` | Give default slots to the unscheduled drafts of a series |
| `create_series` | New series. `quietWeekdays` (`MONDAY` to `SUNDAY`) are days on which nothing of it is published |
| `update_series` | Replace the quiet weekdays of a series. An empty list removes them. Only when the human asks |
| `shift_series` | Move a whole series by days. Call without `apply`, show the plan, then `apply` with its `confirmationHash`. Only when the human asks |
| `cancel_publication` | Cancel. Only when the human asks |
| `unapprove_publication` | Take back an approval, back to `SCHEDULED`. Needs the `approver` role. Only when the human asks |

To upload a local file over MCP, call `request_media_upload`. When `alreadyStored` is true use `asset.id`. Otherwise send the raw bytes with one `PUT` to `uploadUrl` before `expiresAt` (`curl -fsS -T <file> -H 'Content-Type: application/octet-stream' '<uploadUrl>'`, which streams the file from disk) and use the `id` of the answer as `mediaAssetId`. The URL is a credential: do not print it. `ahem media upload` and kit import work too.

## Approval

`approve_publication` exists only when the operator turned MCP approval on. Call `get_publication`, show the human the full preview (and the YouTube notice when the result carries one), wait for an explicit yes about that publication, then pass the returned `confirmationHash`. Any change to the publication makes the hash stale: read it again and ask again.

With MCP approval on, `schedule_publication` also takes `approve: true` with that `confirmationHash`, to schedule and approve in one step. The human must confirm the preview and the new date and time. It needs the `approver` role, and when it is refused nothing is scheduled. Without MCP approval the argument does not exist and is refused.

`shift_series` with `keepApproved: true` keeps approved publications approved, which is an approval: the human must confirm the whole plan, and it needs MCP approval and the `approver` role. Otherwise they are left `SCHEDULED`, and applying such a plan needs the `approver` role, as `unapprove_publication` does.

The same call moves an approved publication to a new time: it stays approved, and a refusal leaves it approved at its old time.

There is no tool to publish now or to retry. That is deliberate.

## Resource

`ahem://rules/calendar` lists the default lead time, time slots, rule severities and daily caps. `validate_calendar` is what the server enforces.
