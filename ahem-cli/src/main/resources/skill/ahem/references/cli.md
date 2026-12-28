# CLI commands

Every command takes `--server`, `--output` (`json` or `table`), `--pretty`, `--no-color` and `--verbose`. Do not pass `--api-key`: the key would end up in the process list and the shell history.

Commands that call the server also take `--profile`, which selects a named profile (a server and a reference to an API key), as does the `AHEM_PROFILE` environment variable. Use the profile the human named and do not switch to another one.

Exit codes: 0 success, 1 failure, 2 usage error, 3 authentication or authorization, 4 server unreachable, 5 a composition blocked by an `ERROR` finding.

## Connection

```shell
ahem version
ahem info
ahem config show
ahem config get server
ahem auth check
ahem whoami
ahem config profile list
ahem lockdown --status
```

`ahem whoami` shows the user the credential belongs to and its roles.

`ahem lockdown --status` only reads. It works with any role on the administrator's keys and answers 403 to other users.

## Accounts and series

```shell
ahem accounts list --page 0 --size 50
ahem accounts health
ahem accounts get <account-id>
ahem series list --page 0 --size 50
ahem series get <slug>
ahem series create <slug> --title "Series title" --quiet-weekday SUNDAY
ahem series update <slug> --quiet-weekday SATURDAY --quiet-weekday SUNDAY
ahem series update <slug> --no-quiet-weekdays
ahem series shift <slug> --from 2027-01-11 --by 2
```

`--quiet-weekday` names a day on which nothing of the series is published. Change the days only when the human asks.

`ahem series shift` moves every publication of the series from `--from` on, all or nothing. It needs a terminal to confirm, or `--yes`: add `--yes` only after the human confirmed the move. It leaves approved publications `SCHEDULED`. Its `--keep-approved` option approves and is for the human: do not use it.

## Kits and media

```shell
ahem kit scan <directory>
ahem kit import <directory> --start 2027-01-11
ahem kit import <directory> --start 2027-01-11 --ai-generated
ahem media upload <file>
ahem media list --page 0 --size 50
ahem media get <media-id>
```

`ahem kit import` reads the local folder and works against a remote server. With `--dry-run` it saves no publication, but it still uploads the media the server lacks. Importing the same kit again updates drafts and scheduled publications and leaves approved or published ones alone. `--ai-generated` marks every publication that `ahem.json` does not decide: use it only when the human says that the whole kit is AI-generated.

## Compose once

```shell
ahem post compose <series>/<post> --text-file post.md --media cover.png --to x --to linkedin --dry-run
ahem post compose <series>/<post> --apply
ahem post composition get <series>/<post>
```

`--dry-run` only previews. Without it the composition is saved and previewed, and `--apply` also creates or updates one draft per account. Nothing is scheduled, approved or published. Without content flags the stored composition is used; with any, `--text` or `--text-file` and `--to` are required and replace it. `--override <network>.<field>=<value or @file>` varies one account. `--only-valid` goes with `--apply`.

## Publications

```shell
ahem pub list --series <slug> --status DRAFT --size 50
ahem pub list --series <slug> --full
ahem pub list --network linkedin --from 2027-01-01 --to 2027-01-31
ahem pub get <publication-id>
ahem pub create --account <account-id> --format X_THREAD --text-file post.txt
ahem pub create --account <account-id> --format INSTAGRAM_IMAGE --text-file caption.txt --media image.jpg --alt-text-file alt.txt
ahem pub create --account <account-id> --format LINKEDIN_POST --text-file post.txt
ahem pub create --account <account-id> --format LINKEDIN_POST --text-file post.txt --media one.png,two.png --alt-text-file one.txt,two.txt
ahem pub schedule <publication-id> --at 2027-01-11T09:00 --zone America/Sao_Paulo
ahem pub set <publication-id> --ai-generated true
ahem pub set <publication-id> --made-for-kids false
ahem pub cancel <publication-id>
ahem pub unapprove <publication-id>
```

`--full` shows every publication of the page with its text, media and steps, for review. A page then holds at most 20.

`--made-for-kids` declares to YouTube whether a video is made for kids: use only the value the human gave. Only a YouTube publication takes it. `pub get` and `pub list --full` show it as `madeForKids`.

`ahem pub schedule` only schedules. Its `--approve` option approves too and is for the human: do not use it. With it an approver also moves an approved publication to a new time in one step; without it an approved publication is not moved.

Formats are `X_THREAD`, `LINKEDIN_DOCUMENT`, `LINKEDIN_VIDEO`, `LINKEDIN_POST`, `INSTAGRAM_CAROUSEL`, `INSTAGRAM_REEL`, `INSTAGRAM_IMAGE`, `YOUTUBE_SHORT` and `YOUTUBE_VIDEO`. `--title-file` gives the title that LinkedIn documents and YouTube need. `LINKEDIN_POST` takes a text and no image, one, or 2 to 20 PNG or JPEG images. `--alt-text-file` is for `INSTAGRAM_IMAGE` and `LINKEDIN_POST` only: one file for a single image, or one for each `--media` file of a LinkedIn post, in order. The CLI cannot edit the text of an existing publication: cancel it and create a new one, with the human's agreement. Cancel or unapprove only when the human asks.

## Calendar, agenda and tasks

```shell
ahem calendar apply-default-slots <slug> --start 2027-01-11
ahem calendar validate <slug>
ahem calendar show <slug> --from 2027-01-11 --to 2027-01-17
ahem rules
ahem agenda <slug> --markdown --lang en
ahem tasks list --status OPEN --series <slug>
```

Close a task with `ahem tasks done` or `ahem tasks dismiss` only after the human says it was handled.

## Metrics

```shell
ahem metrics show <slug>
ahem metrics csv <slug>
ahem metrics collect <publication-id>
ahem metrics set <publication-id> --impressions 100 --note "from the network's own page"
```

Record manual metrics only with numbers the human gave you.

## Your own account and the instance

```shell
ahem me settings show
ahem me network-apps list
ahem admin users list --page 0 --size 50
ahem admin invitations list --page 0 --size 50
```

The `admin` commands need a key of an instance administrator. Never ask for an authenticator code and never pass `--totp`.

## Commands that need the human

`ahem pub approve`, `ahem pub publish-now`, `ahem pub retry`, `ahem accounts connect`, `ahem accounts connect-token`, `ahem accounts remove`, `ahem keys create`, `ahem keys revoke`, `ahem sessions revoke`, `ahem lockdown`, `ahem auth set`, `ahem auth login`, `ahem config profile set`, `ahem config profile remove`, `ahem me settings set`, `ahem me network-apps set`, `ahem me network-apps remove`, `ahem admin users disable`, `ahem admin users enable`, `ahem admin users delete`, `ahem admin invitations create`, `ahem admin invitations revoke` and `ahem admin hash-password` are for the human to run. The one exception is `ahem auth login --device`, which you may start when the session has ended and the human asks you to: give them the address and the code it prints, then wait. The human signs in and chooses the role on their own device, and you never open or approve that page. An authenticator code (`--totp`) is theirs alone: never ask for it.
