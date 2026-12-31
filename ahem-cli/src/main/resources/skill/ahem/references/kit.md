# Content kit layout

A kit is one folder per series. The folder name is the series slug. Each sub folder is a post, ordered by name. Each post has one folder per publication, named `<order>-<kind>`. A folder named `_src` is ignored.

```text
launch-week/
  01-announcement/
    01-linkedin-carousel/
      post.txt
      document-title.txt
      carousel.pdf
    02-x-post/
      post.txt
      reply.txt
      image.png
```

| Kind | Required files | Optional |
|---|---|---|
| `linkedin-carousel` | `post.txt`, `document-title.txt`, `carousel.pdf` | |
| `linkedin-video` | `post.txt`, `video.mp4` | |
| `linkedin-post` | `post.txt` | one `image.png`, `image.jpg` or `image.jpeg` with `alt.txt`, or numbered `image-1.png`, `image-2.jpg` and so on with `alt-1.txt`, `alt-2.txt` |
| `instagram-carousel` | `caption.txt`, `slide-01.png` and following, numbered without gaps (PNG or JPEG) | |
| `instagram-reel` | `caption.txt`, `reel.mp4` | |
| `instagram-image` | `caption.txt`, one `image.png`, `image.jpg` or `image.jpeg` | `alt.txt` |
| `x-thread` | `1-post.txt`, `2-post.txt` and following; other files with the same number are that item's media, up to 20 per post, ordered by the number before the extension (`1-image-1.png`, `1-image-2.png`) | |
| `x-post` | `post.txt` | `reply.txt`; one `image.png` or `image.jpg`, or numbered `image-1.png`, `image-2.png` and so on, up to 20. Any other file is reported and not used |
| `youtube-short` | `title.txt`, `description.txt`, `short.mp4` | |
| `youtube` | `title.txt`, `description.txt`, `video.mp4` | `thumbnail.png` or `thumbnail.jpg` |

Scanned without a manifest, a series uses the time zone `America/Sao_Paulo` and every post needs `--start` on import. Each network of the kit needs a connected account.

## Manifest and composed posts

`ahem.json` at the root of the kit is optional. `ahem kit scan` and `ahem kit import` read it; the `scan_kit` MCP tool does not.

A publication of a `youtube-short` or `youtube` folder may set `madeForKids` in `posts[].publications[]`, for example `{ "folder": "4-youtube-short", "madeForKids": false }`. It is the author's declaration to YouTube: set it only with the value the human gave, never a guess. The import stores it and the human still confirms it at approval. On another network it is a scan problem and is ignored.

`aiGenerated` may be set on the `series`, on a post or on a publication, and the closest one wins. When only part of a kit is AI-generated, set it on each publication, for example `{ "folder": "3-instagram-reel", "aiGenerated": true }`, and leave it out of the `series`.

A post may carry a `composition` in it instead of publication folders: a base `title`, `text` or `textFile` and `media`, and `targets`, one per `network`. A target may set its own `account`, `format`, `at`, `single`, `madeForKids`, `title`, `text` or `textFile` and `media`. Paths are relative to the post folder and stay inside the kit. The import writes drafts with a proposed time, never scheduled publications. An error finding on one target imports nothing of the kit. To see the findings without saving a draft, use `ahem kit import --dry-run`, which uploads missing media, or `import_kit` with `dryRun`, which reads the copy under the server's kits directory and needs the instance administrator.
