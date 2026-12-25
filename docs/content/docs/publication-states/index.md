---
title: Publication states
description: What each status of a publication means and what you can do in it.
---

A publication is one post for one account. It always has one of these statuses. You move it until it is
approved. After that the server does the work.

```text
DRAFT -> SCHEDULED -> APPROVED -> PUBLISHING -> PUBLISHED
                                            \-> FAILED or NEEDS_ATTENTION -> APPROVED (retry)
```

`DRAFT`, `SCHEDULED` and `APPROVED` can also be cancelled.

## TL;DR

- This page says what each status of a publication means, and who can do what in it.
- Start with the table in [What you can do](#what-you-can-do).
- With the default settings, nothing is sent before somebody approves it.

## What you can do

| Status | Meaning | Editor | Approver also |
| --- | --- | --- | --- |
| `DRAFT` | Being written. Nothing happens to it. | edit, schedule, cancel | publish now |
| `SCHEDULED` | Has a time, waits for your approval. | edit, move, cancel | approve, publish now |
| `APPROVED` | Goes out at its time. | unapprove, cancel | publish now |
| `PUBLISHING` | The server is sending it. | none | none |
| `PUBLISHED` | It is on the network. | none | none |
| `FAILED` | Sending gave up. | none | retry |
| `NEEDS_ATTENTION` | The server stopped and wants you to look. | none | retry |
| `CANCELLED` | You dropped it. | none | none |

The [web UI](/docs/web-ui/) offers these actions on the publication page.

## Draft

A new publication is a draft, also when it already has a planned time. Schedule it to move on.

## Scheduled

A scheduled publication is **not** sent. If you do not approve it, it stays `SCHEDULED` after its time
has passed.

An approver does not need a second step. In the web UI, **Schedule and approve** on the publication page
goes straight to `APPROVED`. With the CLI or the REST API the approver has to ask for it, with
`--approve` or `"approve": true`. Over MCP it takes [approval enabled](/docs/mcp/#approval), `approve: true` and the
confirmation hash of the preview. Everyone else waits in `SCHEDULED`.

The same request moves an approved publication to a new time in one step, and it stays `APPROVED`. See
[Move an approved publication](/docs/cli/#move-an-approved-publication).

The exception is a server with `AHEM_APPROVAL_REQUIRED=false`: it then sends scheduled publications
without approval, except on LinkedIn and Instagram, which always need one. The
[Configuration reference](/docs/configuration/) says how to set this and the other server settings.

## Approved

The server picks up approved publications when their time arrives. If it finds one more than 2 hours
late (`AHEM_SCHEDULER_MAX_LATENESS`), for example after it was switched off, it does not send it and
marks it `NEEDS_ATTENTION`. The same limit applies when you approve a publication whose time has passed.

While a [lock down](/docs/self-hosting/compromised/) is on, nothing is sent. Publications whose time
passed go back to `SCHEDULED` with the reason shown, and need a new approval or a new time.

## Publishing

The server sends the publication in one or more steps, for example one upload and then the post. The
publication page lists the steps. You cannot edit or cancel it now.

A step that fails for a passing reason is tried again with a growing delay, up to 5 attempts by default.

## Published

Ahem keeps the link of the post. The publication page, the publications list, the calendar, the agenda and
the dashboard show it as **View on X**, **View on LinkedIn**, **View on Instagram** or **View on YouTube**.
Each account has its own publication, so a post sent to several accounts has one link for each. See
[Links to published posts](/docs/web-ui/#links-to-published-posts).

A publication that failed or needs attention after part of it went out (the first post of an X thread, an
uploaded YouTube video) shows the link on its own page only.

Ahem collects metrics for published posts. See the [Metrics page](/docs/web-ui/#metrics).

## Failed

The attempts ran out, the network refused the request, or the network never finished processing it. The
publication page shows the reason. Fix the cause, then retry.

## Needs attention

The server stopped on purpose. A task is opened with the reason. Common reasons:

- The scheduled time was missed by more than the allowed lateness.
- The daily cap for the account was reached.
- The X budget would be exceeded.
- An account must be connected again.
- The server could not confirm whether the post already exists on the network.
- A lock down interrupted the publication while it was being sent.

Look at the account on the network first: the post may be there already. Then retry if it is not. Steps
that are already done are not run again.

## Retry

Retry approves the publication again. It is sent after the [cancel window](/docs/self-hosting/#cancel-window)
(2 minutes by default), like publish now, so you can still cancel or unapprove it. Retry is refused during a
lock down.

## Cancelled

A cancelled publication stays in the list and cannot be changed or brought back.
