---
title: Calendar rules
description: What Ahem checks in the calendar of a series, and how to keep weekdays free.
---

Ahem checks the calendar of each series against a set of rules and lists what it finds. It never moves a
publication to fix a finding.

## TL;DR

1. Run `ahem calendar validate <series>`, or open the **Calendar** page of the series.
2. Fix every `ERROR`. It blocks approval unless the approver forces it.
3. To keep a weekday free, give the series quiet weekdays, for example `SUNDAY`.
4. To postpone or bring forward a whole series, [shift it](#move-a-whole-series).

## The rules

| Rule | Default severity | It reports |
| --- | --- | --- |
| `MAX_PER_NETWORK_PER_DAY` | `ERROR` | More than one publication for one network on one day. |
| `MIN_LEAD_TIME` | `ERROR` | A scheduled time closer than the minimum lead time. |
| `FORMAT_MIX` | `WARNING` | Image or document posts and videos of LinkedIn and Instagram on the same day. |
| `FORMAT_REPEAT` | `WARNING` | The same kind of day, carousel or video, two days in a row. |
| `YOUTUBE_LONG_AND_SHORT_SAME_DAY` | `ERROR` | A long YouTube video and a Short on the same day. |
| `SERIES_GAP` | `INFO` | A day with nothing scheduled. A quiet weekday is not a gap. |
| `QUIET_WEEKDAY` | `ERROR` | A publication scheduled on a quiet weekday of the series. |

A day is a day in the time zone of the series, not in UTC. In `America/Sao_Paulo`, Sunday at 22:30 is
still Sunday, although UTC is already on Monday.

`ahem rules` shows the severities your server enforces. To change one, set `AHEM_CALENDAR_RULES_` followed
by the rule name to `ERROR`, `WARNING`, `INFO` or `OFF`. The Compose files pass
`AHEM_CALENDAR_RULES_MAX_PER_NETWORK_PER_DAY` and `AHEM_CALENDAR_RULES_QUIET_WEEKDAY` to the server.

## Keep a weekday free

A series has no quiet weekdays until you give it some. The days are `MONDAY` to `SUNDAY`.

1. When you create the series, name the days:

   ```shell
   ahem series create my-series --title "My series" --quiet-weekday SUNDAY
   ```

2. For a series that already exists, set them. The list you give replaces the current one:

   ```shell
   ahem series update my-series --quiet-weekday SATURDAY --quiet-weekday SUNDAY
   ```

3. Validate the calendar, and move each publication that `QUIET_WEEKDAY` names:

   ```shell
   ahem calendar validate my-series
   ```

4. To remove every quiet day, run:

   ```shell
   ahem series update my-series --no-quiet-weekdays
   ```

The same setting is `quietWeekdays` in the [REST API](/docs/rest-api/#quiet-weekdays) and in the MCP tools
`create_series` and `update_series`. In the web UI you tick the days when you create a series with
**New post**. The web UI cannot change them afterwards.

A kit import and the default time slots can put a publication on a quiet weekday. The finding reports it
and you move the publication.

A series with quiet weekdays is checked from its first to its last planned or scheduled day, unless you
give the dates to check.

## Move a whole series

A shift moves every publication of a series from a date on by a number of days, in one step. Moving them one by one
could put two publications of one account on the same day halfway through and be refused. A shift checks only
the calendar it ends with.

```shell
ahem series shift my-series --from 2027-01-11 --by 2
```

The command shows the old time, the new time and the status of each publication, asks for confirmation and then
moves all of them or none. `--yes` skips the question, and without a terminal it is required. A negative number goes
back: `--by=-2`.

- `--from` is a day in the time zone of the series.
- Each publication keeps its time of day in that zone, also across a daylight saving change.
- Quiet weekdays are not counted: with a quiet weekend, one day after Friday is Monday.
- Drafts with a time, scheduled and approved publications move. Every other one is listed with its status and stays.
- The shift is refused when the calendar it ends with has a finding of severity `ERROR` on a moved publication, more
  publications on a UTC day than your daily limit, or more on an account within 24 hours than its publishing cap.
- When a publication changed after the preview, nothing moves and you preview again.

Approved publications are left `SCHEDULED` and listed, so they need a new approval. An `approver` keeps them approved
with `--keep-approved`. For YouTube publications this shows the upload notice, and without a terminal it needs
`--made-for-kids`, as [approving them does](/docs/cli/#youtube-publications).
