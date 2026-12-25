---
title: Web UI
description: Review, approve, schedule and follow your publications in the browser.
---

The web UI is at `/ui/` on your server. Sign in with your username, password and second factor: a code from your authenticator app, a recovery code or a [passkey](/docs/self-hosting/passkeys/#sign-in-with-a-passkey).

## TL;DR

1. Open `/ui/` on your server and sign in with your password and second factor.
2. Choose **New post**, fill in the title and the series, and choose **Create post**.
3. Write the text, tick the accounts and choose **Create drafts**.
4. Open each publication and set the date and time under **Reschedule**.
5. Choose **Schedule and approve** (`approver`), or **Update schedule** (`editor`).
6. To approve what somebody else scheduled, open it from **Publications** and choose **Approve**.

What you can do depends on your role. Each role includes the ones before it:

| Role | Can |
| --- | --- |
| `reader` | Look at publications, the calendar, tasks and metrics. |
| `editor` | Also compose, edit, schedule, move and cancel, take an approval back, and work on tasks and metrics. |
| `approver` | Also approve, publish now and retry. |

Your work is at the top of the navigation: **New post**, **Dashboard**, **Calendar**, **Publications**,
**Tasks**, **Agenda** and **Metrics**. **Settings** and **Server** come below it. On a narrow screen,
**Menu** opens the same list. The UI follows the light or dark setting of your system.

**Settings** also [changes your password](/docs/self-hosting/users/#change-your-password). **Security** holds your
authenticator app, your sessions and your [passkeys](/docs/self-hosting/passkeys/#add-or-remove-a-passkey).

The API and the CLI write a status as `NEEDS_ATTENTION`; the UI shows the same status as **Needs attention**.
For what each status means, see [Publication states](/docs/publication-states/).

## Second factor for outward actions

**Approve**, **Schedule and approve**, **publish now** and **retry** can put something on a network. If your account uses an
authenticator app, the UI asks for a fresh code or passkey when your last check is older than 15 minutes (the
default). After that you return to the confirmation page and confirm there. After **Schedule and
approve** you return to the publication page, with the time you typed, and press the button again.
Bulk approval, a kit import, and connecting or disconnecting an account ask for it too.

## Dashboard

The dashboard shows how many publications are at each step from draft to published, and apart from them the
ones that failed, need attention or were cancelled. Below come the next scheduled ones (times in UTC),
accounts that need attention, calendar rule errors, and a warning while a lock down is on.

## Links to published posts

A published publication has a **View on <network>** link in the publications list, the calendar, the
agenda, the dashboard (under **Recently published**) and on its page. It opens the post on the network in
a new tab.

Ahem only links an `https` address on the network's own host: `x.com`, `www.linkedin.com`,
`instagram.com` or `youtube.com` (with or without `www.`, and `youtu.be`). Any other stored value is left
out of every page, the API, the CLI, the MCP server, the agenda Markdown and the notification webhook.

## Write a new post

An `editor` or higher creates a post with **New post**, in the navigation and on the **Calendar** page.
The **+** on a calendar day fills in that day. While an account is connected and you have no post, the
dashboard offers **Write your first post**.

1. Give a title and, if you like, a planned date. The planned date places the post in your calendar plan;
   it does not publish anything.
2. Choose the series. For your first post there is none yet, so the form creates one: keep the name
   **My posts** or type your own, and set its time zone as an IANA name such as `Europe/Lisbon` (the form
   starts with `America/Sao_Paulo`). Scheduled times of the series are read in that zone. Later, pick an
   existing series, or **New series** to see the same fields again.
3. Choose **Create post**. The [composer](/docs/compose-once/) opens.
4. Write the text, add media, and tick the accounts. Choose **Create drafts**. Nothing is scheduled yet,
   even when you filled in **Scheduled time** on an account: the draft only keeps the time.
5. Open each publication from the result and check it. Under **Reschedule**, enter the date and time. An
   `approver` chooses **Schedule and approve**, and the server publishes it at that time. An `editor`
   chooses **Update schedule**, and the publication waits for an approver.
6. To send it at once, an `approver` chooses **Publish now** on the draft instead.

A new series can also have [quiet days](/docs/calendar-rules/#keep-a-weekday-free): tick the weekdays on
which nothing of it is published.

The series of a post appear in the series list of the **Calendar** page. The web UI cannot rename or
delete a series, or change its quiet days.

## Review and approve

1. Open **Publications**. Filter by status, network or series. The list shows 20 rows per page.
2. Open a publication. Read the text and look at the images, video or PDF. The page also shows the
   scheduled time, the AI disclosure, the steps already run and, after a problem, the reason.
3. Under **Actions**, choose **Approve** and confirm.

Approval needs a **Scheduled** publication, so set a time first. For YouTube, the confirmation (also for publish now) shows
the Made for Kids setting and asks you to tick that you reviewed it.

To approve several at once, tick them in the list and choose **Approve selected**. Check the next page,
then **Approve all**. If one of them cannot be approved, none is.

What you approve is what the page showed. When someone else, or an agent, changes a publication after you
opened it, **Approve**, **Publish now**, **Approve all** and **Schedule and approve** refuse and change nothing:
reload the page, read it again and approve again.

### Calendar errors

When a calendar rule of the series reports an error for the publication, approval stops and shows the
message. You can fix the time, or confirm with the calendar override. **Publish now** does not run this
check.

## Edit

**Edit text and AI flag** is available while the publication is **Draft** or **Scheduled**. You can change the
titles and texts, the alt text where the format supports it, the AI-generated flag and, on YouTube, the
Made for Kids setting.

To change an approved publication, choose **Unapprove** first. It goes back to **Scheduled**. Change it and
approve it again.

A publication that you edit or schedule by hand is no longer updated by [Compose once](/docs/compose-once/).

## Schedule and move

On the publication page, set a date and time under **Reschedule** and choose **Update schedule**. This
also schedules a draft. For an `approver` the button reads **Schedule and approve** and the publication
goes straight to **Approved**: the content next to the form is what you approve. The same calendar rules as
for **Approve** apply, with the same override, and for YouTube the same notice is shown. If somebody
changed the publication after you opened the page, nothing is saved. The time is read in the time zone of the series, or in UTC when there is none,
and must be in the future.

The **Calendar** page shows one month of a series as a grid, with weeks from Monday to Sunday. Use
**Previous month**, **Today** and **Next month** to move around, or choose a series, month and network and
**Apply**. Each publication with a time sits on its day in the time zone of the series, with its network and
status. Today is marked, and so is a day with a calendar error. On a narrow screen the grid becomes a list
of the days that have something to show.

On a draft or scheduled entry, open **Move**, set a new date and time and confirm with **Move**. Moving a
draft schedules it. **Move** never approves, also for an approver. Below the grid, the page lists the calendar findings for the series.

## Cancel

Choose **Cancel** and confirm. You can cancel a draft, scheduled or approved publication. A
cancelled publication cannot be brought back. To stop one that is approved but keep it, use **Unapprove**.

## Publish now and retry

- **Publish now** approves the publication and makes it due at once. It works from **Draft**,
  **Scheduled** and **Approved**.
- **Retry** is for **Failed** and **Needs attention**. Read the reason and check the account on the network
  first, so that you do not post the same thing twice.

## Compose once

On the **Calendar** page, choose **Compose** next to a post, or **Compose this post** on one of its
publications. You write the post once and get one draft per account. [Compose once](/docs/compose-once/)
explains the page. Creating drafts never approves them.

## Tasks and agenda

**Tasks** lists what you have to do by hand, grouped by day. Examples are a publication that needs
attention, LinkedIn numbers to type in, an AI label to add on Instagram, or the Made for Kids setting on
YouTube. **Done** and **Dismiss** close a task in Ahem. They change nothing on the network.

**Agenda** lists the publications of a series day by day, with their open tasks, in Portuguese or
English. **Download Markdown** saves it as a file.

## Metrics

Choose a series on the **Metrics** page. It compares groups of publications per 1,000 impressions, by
LinkedIn format, network or format, and lists the numbers for each publication.

- **Collect now** asks the network for the numbers again.
- **Edit manual** opens a form and stores numbers that you type in.
- **Download CSV** saves the numbers of the series.

For LinkedIn numbers that Ahem cannot read, a task with a form appears on **Tasks**.

## Accounts and import

**Accounts** shows the connected accounts and when their access expires. Connecting or disconnecting one
needs the `approver` role, and each user sees and changes only their own. For a network that is not ready,
the administrator sees which settings are missing and the callback URL to register. See [Networks](/docs/networks/) for the setup. While no account
is connected, the **Dashboard** says so and shows the next step.

**Import** appears when your account may import folders that are on the server. It previews a
[content kit](/docs/kit-format/) before anything is created.

To stop all publishing at once, see [If you think you were compromised](/docs/self-hosting/compromised/).
