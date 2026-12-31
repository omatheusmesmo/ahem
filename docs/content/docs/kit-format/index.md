---
title: Kit format
description: The content kit folder layout that Ahem imports.
---

A kit is one folder per series. It holds one folder per post, and each post holds one numbered folder per publication with the text and media files.

```text
my-series/
  ahem.json
  post-01-launch/
    1-linkedin-carousel/   post.txt  carousel.pdf  document-title.txt
    2-instagram-carousel/  caption.txt  slide-01.png  slide-02.png
    3-x-thread/            1-post.txt  1-video.mp4  2-reply.txt
    4-youtube-short/       title.txt  description.txt  short.mp4
  post-02-follow-up/
    1-linkedin-post/       post.txt  image-1.png  alt-1.txt
```

## TL;DR

- This page describes the folder layout Ahem imports, for anyone who prepares a series of posts as files.
- Start with [Folders](#folders) and [Publication kinds](#publication-kinds).
- To bring a kit in, see [Import](#import).

## Folders

- The name of the series folder is the slug of the series.
- Every folder in it is one post, except `_src`, which is skipped. Keep other folders out of the kit.
- Posts are numbered in the order of their folder names, so pad the numbers: `post-02` sorts before `post-10`.
- A publication folder is named `<order>-<kind>`. A folder with another name or an unknown kind is skipped, and so is a publication with a missing file. `ahem kit scan`, `ahem kit import` and the server-side import report what they skip.

A post may instead be [composed once](/docs/compose-once/#content-kit): its folder holds the text and media, and a `composition` in `ahem.json` names the networks. It has no publication folders.

## Publication kinds

| Kind | Format | Files |
| --- | --- | --- |
| `linkedin-carousel` | `LINKEDIN_DOCUMENT` | `post.txt`, `carousel.pdf`, `document-title.txt` |
| `linkedin-video` | `LINKEDIN_VIDEO` | `post.txt`, `video.mp4` |
| `linkedin-post` | `LINKEDIN_POST` | `post.txt`, and optionally one `image.png` or `image.jpg`, or numbered `image-1`, `image-2` and so on. `alt.txt` describes the single image, `alt-2.txt` describes `image-2` |
| `instagram-carousel` | `INSTAGRAM_CAROUSEL` | `caption.txt`, `slide-01.png` or `.jpg` onwards, numbered without gaps |
| `instagram-reel` | `INSTAGRAM_REEL` | `caption.txt`, `reel.mp4` |
| `instagram-image` | `INSTAGRAM_IMAGE` | `caption.txt`, exactly one `image.png` or `image.jpg`, optionally `alt.txt` |
| `x-thread` | `X_THREAD` | one post per leading number, starting at 1 without gaps: the text in `N-*.txt`, its media in the other files with the same number, up to 20 for each post. Images go out in the order of the number before the extension: `1-image-2.png` comes before `1-image-10.png` |
| `x-post` | `X_THREAD` | `post.txt`, optionally one `image.png` or `image.jpg`, or numbered `image-1`, `image-2` and so on (up to 20), optionally `reply.txt` as a reply. Any other file is reported and not used |
| `youtube-short` | `YOUTUBE_SHORT` | `title.txt`, `description.txt`, `short.mp4` |
| `youtube` | `YOUTUBE_VIDEO` | `title.txt`, `description.txt`, `video.mp4`, optionally `thumbnail.png` or `.jpg` |

Text files are UTF-8, and leading and trailing whitespace is removed.

## Manifest

`ahem.json` at the root of the kit is optional:

```json
{
  "series": { "slug": "my-series", "title": "My series", "timezone": "America/Sao_Paulo" },
  "accounts": { "x": "my_handle" },
  "posts": [
    {
      "folder": "post-01-launch",
      "date": "2027-03-01",
      "publications": [
        { "folder": "3-x-thread", "at": "10:00" },
        { "folder": "4-youtube-short", "madeForKids": false }
      ]
    }
  ]
}
```

- Without it, the time zone is `America/Sao_Paulo`.
- `accounts` names the account to use by handle or external id. It matters only when a network has more than one connected account. The keys are `linkedin`, `x`, `instagram` and `youtube`.
- `aiGenerated` (`true` or `false`) marks content as AI generated. It can be set on `series`, on a post or on a publication, and the closest one wins. When only some publications need the label, for example a narrated video next to a carousel, set it on those publications and not on the series. X, Instagram and YouTube receive it as a disclosure.
- `madeForKids` (`true` or `false`) is your declaration to YouTube of whether a video is made for kids. It is set on a `youtube-short` or `youtube` publication only, and the import stores it on the publication. You still see it and confirm it when you approve. On a publication of another network it is reported as a problem and ignored. Without it the value stays as it was, which is unset for a new publication.

`ahem kit scan`, `ahem kit import` and the import of a folder by the server all read it. The `scan_kit` tool of the MCP server does not. `ahem kit import` refuses a kit whose `ahem.json` it cannot parse.

## Dates, accounts and status

- Every network in the kit needs a connected account before the import.
- A post without a `date` in the manifest gets the start date plus its position: the first post on the start date, the second one day later. The start date is then required.
- A publication gets the `at` time of the manifest, or else the default slot of its network (`ahem.calendar.slots.*`). With a time it is imported as `SCHEDULED`, without one as `DRAFT`. An import never approves anything.
- Importing the same kit again updates its publications that are still `DRAFT` or `SCHEDULED` and leaves the others alone. New post folders must sort after the existing ones.

## Import

From your machine, with the CLI. It scans the folder, uploads the media the server does not have yet and sends the rest:

```shell
ahem kit scan ./my-series
ahem kit import ./my-series --start 2027-03-01
```

`ahem kit import --dry-run` reads the same local folder and asks the server to check it. It saves no publication, but it uploads the media the server lacks, which stays there. Use `ahem kit scan` to check a folder without the server changing.

On the server, put the kit under the kits folder (`AHEM_KITS_ROOT`, default `/data/kits`) and import it by its path relative to that folder:

```shell
curl -H "Authorization: Bearer $AHEM_API_KEY" -H "Content-Type: application/json" \
  -d '{"path":"my-series","startDate":"2027-03-01","dryRun":true}' \
  http://localhost:8080/api/v1/kits/import-path
```

Remove `"dryRun":true` to import. The `import_kit` tool of the MCP server does the same. The path is read on the server, under its kits root, not on the agent's machine.
