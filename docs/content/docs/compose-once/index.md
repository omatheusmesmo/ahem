---
title: Compose once
description: Write a post once and get one draft per network, with small variations where a network needs them.
---

A composition is the base content of a post: an optional title, a body and an ordered list of uploaded
media. Each target is one connected account. Applying the composition creates one ordinary draft per
target. It never schedules, approves or publishes anything: you review each draft, then schedule and
approve it as usual.

This page describes the REST API. Saving, previewing and applying need an `editor` key.

## Save and preview

```bash
curl -X PUT "$AHEM_URL/api/v1/posts/$POST_ID/composition" \
  -H "Authorization: Bearer $AHEM_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "title": "The experiment",
    "body": "What we tried, and what happened.",
    "media": ["<image id>", "<pdf id>"],
    "targets": [
      {"accountId": "<x account>", "override": {"text": "The short version."}},
      {"accountId": "<linkedin account>"},
      {"accountId": "<instagram account>", "scheduledAt": "2027-03-01T12:00:00Z"}
    ]
  }'

curl -X POST "$AHEM_URL/api/v1/posts/$POST_ID/composition/preview" \
  -H "Authorization: Bearer $AHEM_KEY" -H "Content-Type: application/json"
```

The preview writes nothing. It also takes a composition in the body, to look at one that is not saved.
`GET .../composition` answers with the revision in `ETag`; send it back as `If-Match` on `PUT` so that
you do not overwrite a change made meanwhile.

## Apply

```bash
curl -X POST "$AHEM_URL/api/v1/posts/$POST_ID/composition/apply" \
  -H "Authorization: Bearer $AHEM_KEY" -H "Content-Type: application/json" -d '{}'
```

When a target has an error nothing is written. Send `{"onlyValid": true}` to write the others. Applying
again updates the drafts that you did not edit yourself and leaves the rest alone, saying why: the status
of the publication, `customized`, `unchanged` or `target removed`. Removing a target does not remove its
publication: cancel it if you no longer want it.

## How a target is built

- Without a `format`, the media decide. X: a thread. LinkedIn: a video, else a PDF document, else a post.
  Instagram: a Reel, a carousel or a single image. YouTube: a Short when the video fits its limits, else a
  video.
- Each format takes the media it accepts, in order. Files that do not fit are an error, not dropped.
- A text over a limit is an error with the limit, the length and the excess. It is never cut.
- On X the body is split at blank lines, then at sentence ends. `"single": true` keeps one post.
- A format that needs a title uses the composition title, or the title of the post.
- Only one account per network can receive a composition.
- `aiGenerated` on the composition and `madeForKids` on a YouTube target are copied to the drafts.

`override` replaces `title`, `text` or `media` for one target, or gives the full list of `items`.

## Findings and limits

Findings have a `severity` (`ERROR`, `WARNING` or `INFO`), the `accountId`, the `field`, a `message` and,
for counts, `limit`, `found` and `excess`. `GET /api/v1/formats` serves the limits the server enforces.

Media that is part of a composition cannot be deleted until you take it out of the composition.
