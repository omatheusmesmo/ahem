---
title: Compose once
description: Write a post once and get one draft per network, with small variations where a network needs them.
---

A composition is the base content of a post: an optional title, a body and an ordered list of uploaded
media. Each target is one connected account. Applying the composition creates one ordinary draft per
target. It never schedules, approves or publishes anything: you review each draft, then schedule and
approve it as usual.

## TL;DR

1. Open the composer with **Compose** next to a post on the **Calendar** page, or **Compose this post** on a publication.
2. Write the base title and text, and tick the files.
3. Tick the accounts that should receive the post.
4. Use **Customise for this network** where an account needs something else.
5. Choose **Preview** to check each post.
6. Choose **Create drafts**, then schedule and approve each draft.

You can compose in the web UI, with the CLI, over MCP or over the REST API. All use the same rules. Saving, previewing
and applying need an `editor` key or role.

## In the web UI

Open the composer with **Compose** next to a post under the calendar of its series, or with **Compose this
post** on one of its publications. It needs the `editor` role.

- Write the base title and text, and tick the files to add. **Up**, **Down** and **Remove** order them.
- Tick the accounts that should receive the post. Each one gets its own card with the format, an optional
  scheduled time in the time zone of the series, and the findings for that account.
- **Customise for this network** opens a title, a text and a media list for one account. An empty field
  keeps the base. **Back to the base** removes them.
- **Preview** shows each post as it would be sent, with the thread split and the counter of that network.
  It saves nothing. The page needs no JavaScript, so counters change when you preview. For a LinkedIn
  document built from image slides, the preview lists the slides in the order of the pages.
- **Save** stores the composition. **Create drafts** saves it and applies it, then lists what was created,
  updated, skipped and refused, with a link to each publication. Approval stays on the publication page.

An item list given to an account over the REST API is shown as such and kept until you go back to the base.

## Command line

```bash
ahem post compose launch/intro \
  --text-file post.md --media cover.png \
  --to x --to linkedin --to instagram:ahem \
  --override x.text="The short version." --dry-run

ahem post compose launch/intro --apply
ahem post composition get launch/intro
```

- `--dry-run` only previews. `--apply` saves and creates or updates the drafts. With neither, the
  composition is saved and previewed.
- Without any content flag the stored composition is used. With one, it replaces the stored composition,
  so `--text` or `--text-file` and `--to` are required.
- `--media` takes an asset id or a file, which is uploaded first, also on a dry run.
- `--to` is `<network>[:<handle or account id>]`. The account is required when the network has several.
- `--override <network>.<field>=<value or @file>` takes `title`, `text`, `media` (a comma separated list,
  empty for none), `format`, `schedule`, `single` and `made-for-kids`. Write `@@` for a value that starts
  with `@`.
- `--schedule` proposes a time, in the zone of the series when it has no offset. The publication stays a
  draft.
- `--file` takes JSON in the shape `post composition get` prints.
- `--output table` prints tables instead of JSON. `--only-valid` goes with `--apply`.

The exit code is `0` on success and `5` when an `ERROR` finding blocked it, including on a preview. The
other codes are those of every command: `2` usage, `3` authentication or permission, `4` unreachable,
`1` anything else.

## MCP

`preview_composition` and `compose_post` of the MCP server take the post as its UUID or as
`<series>/<post>`, and optionally the whole composition. Without one they use the stored composition.

- `preview_composition` writes nothing.
- `compose_post` saves the composition and creates or updates drafts. It cannot approve, schedule or
  publish, whatever `ahem.mcp.allow-approval` says. When a target has an error, the findings come back as
  a tool error with structured content and nothing is applied, unless `onlyValid` is set. The composition
  itself stays saved.

## Content kit

A post of a kit may carry a `composition` in `ahem.json` instead of network folders:

```json
{
  "posts": [
    {
      "folder": "01-launch",
      "date": "2027-03-01",
      "composition": {
        "textFile": "post.md",
        "media": ["cover.png"],
        "targets": [
          {"network": "linkedin"},
          {"network": "x", "text": "The short version.", "at": "09:30"},
          {"network": "instagram", "account": "ahem"}
        ]
      }
    }
  ]
}
```

The base has `title`, `text` or `textFile` and `media`. A target has `network` and optionally `account`,
`format`, `at`, `single`, `madeForKids`, `title`, `text` or `textFile`, and `media`. Paths are relative to
the post folder and must stay inside the kit. An absent `media` keeps the base files and `[]` means none.

The import writes drafts, never scheduled publications: the planned date and `at`, or the default time of
the network, are stored on the draft as its proposed time. When a target has an error, nothing of the kit
is imported. A dry run reports the same findings without saving a draft: `ahem kit import --dry-run`, `import_kit` with
`dryRun`, or the preview of the web import page. `import_kit` and the web page read the copy of the kit under the
server's kits directory and need the instance administrator. `ahem kit import` reads the local folder, with and
without `--dry-run`: both upload the media the server lacks, which stays there, and both list the folders they
left out. When an import is refused nothing else is imported. `ahem kit scan` only checks the files. Importing
again replaces the stored composition and updates the drafts you did not edit.

## Over the REST API

Saving, previewing and applying need an `editor` key.

### Save and preview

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

### Apply

```bash
curl -X POST "$AHEM_URL/api/v1/posts/$POST_ID/composition/apply" \
  -H "Authorization: Bearer $AHEM_KEY" -H "Content-Type: application/json" -d '{}'
```

When a target has an error nothing is written. Send `{"onlyValid": true}` to write the others. Applying
again updates the drafts that you did not edit yourself and leaves the rest alone, saying why: the status
of the publication, `customized`, `unchanged` or `target removed`. Removing a target does not remove its
publication: cancel it if you no longer want it.

## How a target is built

- Without a `format`, the media decide (see below for documents built from images). X: a thread. LinkedIn: a video, else a PDF document, else a post.
  Instagram: a Reel, a carousel or a single image. YouTube: a Short when the video fits its limits, else a
  video.
- Each format takes the media it accepts, in order. Files that do not fit are an error, not dropped.
- A text over a limit is an error with the limit, the length and the excess. It is never cut.
- On X a body over the limit of the account (280, or 25,000 with [X Premium](/docs/networks/x/#long-posts-with-x-premium)) is split at blank lines, then at sentence ends. `"single": true` keeps one post.
- A format that needs a title uses the composition title, or the title of the post.
- Only one account per network can receive a composition.
- `aiGenerated` on the composition and `madeForKids` on a YouTube target are copied to the drafts.

`override` replaces `title`, `text` or `media` for one target, or gives the full list of `items`.

## LinkedIn documents from slides

Choose `"format": "LINKEDIN_DOCUMENT"` on the LinkedIn target and give it images, and you do not have to
upload a PDF: applying builds one, with one page per image, in the order of the media. Without a `format`,
images still make a LinkedIn post. If the target has a PDF, that PDF is used and the images are ignored.
A full list of `items` is taken as written, so it needs a PDF of its own.

The preview only says that a document will be built. After applying, open the draft to get the media asset
id and check the file with `GET /api/v1/media/{id}/content` before you schedule and approve it. The
document is an ordinary media asset named `slides.pdf`. Applying again with the same slides uses the same
asset. When you change the slides, the earlier document stays in your media until you delete it.

- JPEG slides are copied into the PDF as they are. CMYK files and files rotated by their EXIF orientation
  are refused: export them as upright RGB or greyscale.
- PNG slides are turned into JPEG at their own size, with the background colour and quality of
  `AHEM_MEDIA_INSTAGRAM_JPEG_*`. A PNG slide takes at most 8,000,000 pixels.
- A document takes at most 300 pages and 100 MB (LinkedIn's limits).

The preview reports all of these except two, which only show when applying: a damaged PNG, and a document
that passes 100 MB once its PNG slides are turned into JPEG.

## Media that was removed

The [media cleanup](/docs/self-hosting/#media-cleanup) removes files after everything that used them was published or cancelled. The composition stays readable and shows "File removed after publishing" for such a file. Saving or applying it for a new target asks you to upload the same file again.

## Findings and limits

Findings have a `severity` (`ERROR`, `WARNING` or `INFO`), the `accountId`, the `field`, a `message` and,
for counts, `limit`, `found` and `excess`. `GET /api/v1/formats` serves the limits the server enforces.

Media that is part of a composition cannot be deleted until you take it out of the composition.
