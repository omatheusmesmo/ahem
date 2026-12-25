---
title: Security alerts and audit log
description: The audit log lines, the security alerts sent to the notify webhook, a CrowdSec example and how to reach a chat or push service.
---

The audit log is kept in the database and read through `/ui/audit`, `GET /api/v1/admin/audit`, `ahem audit` and MCP. Two things keep it useful when the database cannot be trusted: a copy of every event in the server log, and alerts sent out as things happen.

## TL;DR

1. Set `AHEM_NOTIFY_WEBHOOK_URL` to the address that should receive the alerts.
2. Set `AHEM_NOTIFY_WEBHOOK_SECRET` so that each request is signed.
3. For Slack, Discord or ntfy, shape the URL as in [Send the webhook to a chat or push service](#send-the-webhook-to-a-chat-or-push-service).
4. Read the audit log at `/ui/audit` or with `ahem audit`.
5. Optional: [ban addresses with CrowdSec](#ban-addresses-with-crowdsec), only once `clientAddress` is the visitor and not your proxy.

## Audit log lines

Every audit event is written as one log line in the category `ahem.audit`, with the message `audit event` and the values in the `mdc` object of the production JSON format. A line looks like this (shown wrapped, with the other standard fields left out):

```json
{"timestamp":"2026-12-21T14:03:11.482Z","loggerName":"ahem.audit","level":"INFO","message":"audit event",
 "mdc":{"eventId":"0b9d2c4e-5f7a-4c1b-9a57-2f7d6d1f3a10","actor":"admin","actorType":"web",
        "action":"LOGIN_LOCKED","target":"totp","outcome":"FAILURE","clientAddress":"203.0.113.9"}}
```

The order of the fields is not fixed: read the line with a JSON parser. An absent target or address is an empty string. Control characters in a value are replaced with `?`, and the JSON encoding escapes quotes, so a value cannot start a new line or add a field.

The line is written when the event is recorded, before the database commit, so it exists even when the commit fails.

For `ACCOUNT_CONNECTED` and `ACCOUNT_DISCONNECTED` the target is the account id, a space and the network, such as `6c1f0e0a-8a0f-4a55-9d0e-3f1f2b6b9f11 X`, in this line and wherever the audit log is read. The handle and display name are never written to the audit log, because disconnecting an account deletes its profile data. Events recorded by earlier versions hold the id alone.

No token, password, recovery code or TOTP value is written. When a sign-in uses a name that matches no account, `actor` and `actorType` are `unverified`, because the text can be a password typed into the wrong field. The audit log in the database still keeps what was typed.

`clientAddress` is the address Ahem sees. Behind a proxy or a tunnel it is the address of the proxy unless proxy forwarding is configured: read [Public access](/docs/self-hosting/public-access/) before you act on it.

## Security alerts

Set `AHEM_NOTIFY_WEBHOOK_URL` and the alerts are sent to it, next to the publication notifications. Each alert is a `POST` with `X-Ahem-Event: security.alert` and, when `AHEM_NOTIFY_WEBHOOK_SECRET` is set, `X-Ahem-Signature-256: sha256=<hex>`, the HMAC-SHA256 of the body.

```json
{"event":"security.alert","alert":"API_KEY_CREATED",
 "text":"An API key was created from 203.0.113.9",
 "eventId":"0b9d2c4e-5f7a-4c1b-9a57-2f7d6d1f3a10","action":"API_KEY_CREATED","actor":"admin","actorType":"web",
 "actorUser":null,"target":"6c1f0e0a-8a0f-4a55-9d0e-3f1f2b6b9f11","publicationId":null,"title":null,
 "outcome":"SUCCESS","clientAddress":"203.0.113.9",
 "occurredAt":"2026-12-21T14:03:11.482Z","droppedAlerts":0,
 "attachments":[{"color":"#efa51c","title":"API key created",
   "title_link":"https://ahem.example.com/ui/audit",
   "fields":[{"title":"Who","value":"`admin`","short":true},
             {"title":"Address","value":"`203.0.113.9`","short":true},
             {"title":"Target","value":"`6c1f0e0a-8a0f-4a55-9d0e-3f1f2b6b9f11`","short":true},
             {"title":"When","value":"2026-12-21 14:03 UTC","short":true}],
   "footer":"Ahem","ts":1797861791,"mrkdwn_in":["fields"]}]}
```

`text` is one sentence from a fixed list, followed by the address, for example "An API key was created from 203.0.113.9" or "A user signed in from 203.0.113.9, an address not seen recently". A connected or disconnected account is named by its network when it belongs to an instance administrator, for example "An Instagram account was connected from 203.0.113.9" (see [Which account it was](#which-account-it-was)). An alert of the server itself, such as `STORAGE_LOW`, has no address. An alert you added through `AHEM_NOTIFY_ALERTS_ACTIONS` that has no sentence reads `Ahem security alert: NAME from <address>`. Treat `actor`, `target` and `title` as untrusted text.

### What you see in Discord and Slack

`attachments` is a card in the [Slack attachment format](https://docs.slack.dev/legacy/legacy-messaging/legacy-secondary-message-attachments). Slack incoming webhooks and the Slack-compatible endpoint of Discord both accept it. The card was tried against Discord; for Slack this description follows its documentation.

1. The sentence of `text` appears as the message.
2. Below it is a card with a coloured bar at the side. Red (cherry) means danger, such as a lock down or repeated failed sign-ins. Yellow (honey) means something to check. Green (menthol) means good news, such as a lock down that was lifted.
3. The card has a short title and small labelled values: who, the owner of the key when that is someone else, the address, the target, the network and title of a publication, the network and handle of a connected or disconnected account, and when. A publication notification shows the network, a link to the published post, or the reason of a failure.
4. The title is a link to the audit page. For a publication notification it opens the publication instead, and for an expiring connection the Accounts page.
5. The footer says Ahem and shows the time of the event.

The title is a link only when `AHEM_PUBLIC_BASE_URL` is the address you open Ahem at. While it keeps its default, `http://localhost:8080`, there is no link and `title_link` is left out.

ntfy and other services that only read `text` show the sentence alone.

### Which account it was

An `ACCOUNT_CONNECTED` or `ACCOUNT_DISCONNECTED` alert for an account of an instance administrator says which one it is. The sentence names the network, and the card has these fields:

| Field | Value |
| --- | --- |
| Who | The actor, such as `admin` or `oauth-callback`. |
| Owner | The owner of the API key or OAuth grant that acted, when one did. |
| Address | The client address. |
| Network | `Instagram`, `LinkedIn`, `X` or `YouTube`. |
| Account | The handle of the account, or its display name when it has no handle to show. |
| When | The time of the event, in UTC. |

The card has no Target field then, because the account id says nothing to a reader. The `target` property of the JSON body still carries the id alone, and the handle is never part of the sentence, so a service that reads only `text` shows the network without the handle. The handle of a disconnected account is read before it is deleted and is sent in this alert only. Your chat service keeps the message, so delete it there if the handle must not remain anywhere.

For an account of any other user the alert does not say which network or account it is: the sentence reads "A social account was connected from <address>" (or "disconnected") and the card shows the account id as Target.

### Untrusted values

Names of users, keys and OAuth clients, targets, publication titles and account handles are typed by people. Ahem never puts them in `text` or in a card title. They appear only as field values, inside an inline code span, so that a name such as `@everyone` or a link cannot mention anyone or be clicked. Before that, Ahem removes backticks, control characters and invisible formatting characters, replaces `<` and `>` with look-alike characters, and cuts the value after 120 characters. A failed sign-in for an unknown name shows `unverified`, never the typed name.

The other JSON fields keep the values as they are. A relay of your own that forwards them to a chat must do the same.

An alert about one publication (`PUBLICATION_PUBLISH_NOW`, `PUBLICATION_APPROVED_DUE`, and `PUBLICATION_APPROVED` or `PUBLICATION_RETRIED` if you add them) carries its id in `publicationId` and, when the publication belongs to an instance administrator, the title of its post in `title`. The webhook belongs to the operator, so the titles of other users stay out of it, and a `KIT_IMPORTED` alert for another user has no `target`. No alert carries post text, a token or a code.

When an API key or an OAuth grant acted, `actor` is the name of the key or of the OAuth client, which its owner chose and which can copy somebody else's. `actorUser` then holds the user name of the owner; it is `null` otherwise. The audit page shows the same name next to the actor.

| Alert | Sent when |
| --- | --- |
| `LOGIN_LOCKED` | An account is locked or a throttled sign-in is refused. Once per account and window. |
| `LOGIN_PROXY_MISMATCH` | A sign-in is refused because the [proxy identity](/docs/self-hosting/public-access/#binding-sign-in-to-the-identity) does not belong to the account. It also counts as a failed sign-in. |
| `REPEATED_LOGIN_FAILURES` | Failed sign-ins reach the threshold within the window, counted over all accounts and addresses. Once per window. |
| `LOGIN_NEW_ADDRESS` | A sign-in succeeds from an address with no successful sign-in of that user within the lookback. |
| `TOTP_ENROLLED`, `TOTP_REPLACED` | A second factor is enrolled or replaced. |
| `PASSKEY_REGISTERED`, `PASSKEY_REMOVED` | A passkey is added to an account or removed from it. |
| `PASSKEY_ONLY_ENABLED`, `PASSKEY_ONLY_DISABLED` | A user turns [passkey only](/docs/self-hosting/passkeys/#passkey-only) on or off. |
| `RECOVERY_CODE_USED` | A recovery code signs in or passes a step-up. |
| `API_KEY_CREATED`, `API_KEY_REVOKED` | An API key is created or revoked. |
| `OAUTH_APPROVER_GRANTED` | The consent page or the device page grants `approver` to an OAuth client. |
| `OAUTH_DEVICE_APPROVED` | A sign-in from another device is approved on `/ui/device`. |
| `ACCOUNT_DISCONNECTED` | A social account is disconnected. See [which account it was](#which-account-it-was). |
| `VAULT_ROTATED`, `VAULT_MIGRATED` | The vault is rotated or migrated. |
| `SIGN_OUT_EVERYWHERE` | Every web session of a user is ended. |
| `LOCKDOWN_ENTERED`, `LOCKDOWN_LIFTED` | A [lock down](/docs/self-hosting/compromised/) starts or is lifted. |
| `INVITATION_CREATED`, `INVITATION_ACCEPTED` | A [user](/docs/self-hosting/users/) is invited or accepts an invitation. |
| `USER_ROLE_CHANGED`, `USER_DISABLED`, `USER_ENABLED` | An instance administrator changes a user. |
| `PASSWORD_CHANGED` | A user changes their password. |
| `USER_DELETION_REQUESTED`, `USER_DELETED` | An administrator deletes a user. |
| `PUBLICATION_PUBLISH_NOW` | Publish now is requested. |
| `PUBLICATION_APPROVED_DUE` | A publication is approved after its scheduled time, or less than the grace period before it, so it goes out once the [cancel window](/docs/self-hosting/#cancel-window) ends. One alert per publication, also in a bulk approval. |
| `KIT_IMPORTED` | A content kit is imported (a dry run is not). |
| `ACCOUNT_CONNECTED` | A social account is connected. See [which account it was](#which-account-it-was). The actor is `oauth-callback`: the network redirect does not say who started the connection. |
| `STEP_UP_NEW_ADDRESS` | A step-up succeeds from an address with no successful sign-in or step-up of that user within the lookback. |
| `STORAGE_LOW` | The free space of the media volume drops below twice `AHEM_MEDIA_MIN_FREE_SPACE`. Once, until it has been above three times the reserve. The `actor` is `system` and there is no address. |

`AHEM_NOTIFY_ALERTS_ACTIONS` replaces the whole list. Besides the names above it takes any audit action, such as `PUBLICATION_APPROVED`. A name Ahem does not know is reported with a warning at startup.

| Variable | Default | Notes |
| --- | --- | --- |
| `AHEM_NOTIFY_WEBHOOK_URL` | empty | No URL, no notifications and no alerts. |
| `AHEM_NOTIFY_WEBHOOK_SECRET` | empty | Signs every request. |
| `AHEM_NOTIFY_WEBHOOK_TIMEOUT` | `PT5S` | How long one request may wait for an answer. |
| `AHEM_NOTIFY_ALERTS_ENABLED` | `true` | `false` keeps the publication notifications and sends no alerts. |
| `AHEM_NOTIFY_ALERTS_ACTIONS` | the names above | Upper case names separated by commas. |
| `AHEM_NOTIFY_ALERTS_QUEUE_CAPACITY` | `100` | Alerts waiting for delivery, from 1 to 10000. |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_THRESHOLD` | `5` | Failed sign-ins that raise `REPEATED_LOGIN_FAILURES`. |
| `AHEM_NOTIFY_ALERTS_FAILED_SIGN_IN_WINDOW` | `PT15M` | Window of that count and of the one alert per locked account. |
| `AHEM_NOTIFY_ALERTS_NEW_ADDRESS_LOOKBACK` | `P30D` | How far back a sign-in (or, for step-up, a step-up) makes an address known. Audit events that were purged no longer count. |

Delivery never delays or fails the request that caused the event. It is attempted once. When the queue is full the alert is dropped, a warning is logged and `droppedAlerts` of later alerts counts it since the start of the server. Alerts still queued when the server stops are lost, and the counters reset on restart. The audit log and the log lines keep every event regardless.

When the endpoint refuses a delivery, the server log has a warning with the status it answered and the event, for example `Webhook endpoint returned HTTP 400 for event security.alert`, next to the line that names the alert that was not delivered. A `400` usually means the endpoint does not take the body (for Discord, check the `/slack` suffix below), a `401` or a `404` that the address is wrong. A delivery that got no answer (a timeout, a refused connection) has `Webhook delivery got no answer for event security.alert: <cause>` instead, where the cause is the class of the failure. The address of the webhook is never logged.

## Send the webhook to a chat or push service

These follow the documentation of each service. The Discord one was tried against the live service; the others were not.

- **Slack and compatible services.** A [Slack incoming webhook](https://docs.slack.dev/messaging/sending-messages-using-incoming-webhooks) needs a JSON body with `text`, which both the alerts and the publication notifications have: use its URL as `AHEM_NOTIFY_WEBHOOK_URL`. Slack does not document what it does with the other fields.
- **Discord.** Add `/slack` to the Discord webhook URL to use its [Slack-compatible endpoint](https://docs.discord.com/developers/resources/webhook).

### Discord, step by step

1. In Discord, open the settings of the channel that should receive the messages (**Edit Channel**).
2. Choose **Integrations**, then **Webhooks**, then **New Webhook**.
3. Give the webhook a name, for example `Ahem`, and choose **Copy Webhook URL**.
4. Add `/slack` to the end of the copied address, with no space: `https://discord.com/api/webhooks/<id>/<token>/slack`.
5. Set that as `AHEM_NOTIFY_WEBHOOK_URL` and restart the server.
6. Do something that raises an alert, for example create an API key and revoke it. A message from the webhook appears in the channel.

Without `/slack` Discord refuses every message, because its own endpoint expects another body. The server log then has `Webhook endpoint returned HTTP <status> for event security.alert`. Leave `AHEM_NOTIFY_WEBHOOK_SECRET` empty: Discord does not check the signature.
- **ntfy.** [Message templating](https://docs.ntfy.sh/publish/) can take `text` from the JSON body. The braces of the template must be percent-encoded in the URL: `https://ntfy.sh/<topic>?tpl=yes&m=%7B%7B.text%7D%7D`.
- **Anything else.** Point the webhook at a small relay of your own that checks the signature and forwards what you want.

The URL of a chat webhook is itself a credential. Keep it in `deploy/.env`, which is never committed. Chat services do not check `X-Ahem-Signature-256`.

## Ban addresses with CrowdSec

This example bans an address after repeated failed sign-ins. It follows the CrowdSec documentation of the [parser format](https://docs.crowdsec.net/docs/next/log_processor/parsers/format), the [scenario format](https://docs.crowdsec.net/docs/next/log_processor/scenarios/format), the [JSON helpers](https://docs.crowdsec.net/docs/next/expr/json_helpers) and the [Docker data source](https://docs.crowdsec.net/docs/next/log_processor/data_sources/docker). It was not run against a CrowdSec installation: test it with `cscli explain` on your own log lines before you rely on it. It assumes the usual `s00-raw` parsers are installed.

Acquisition, for example `/etc/crowdsec/acquis.d/ahem.yaml`:

```yaml
source: docker
container_name_regexp:
  - ^ahem-ahem-
labels:
  type: ahem
```

Parser, `/etc/crowdsec/parsers/s01-parse/ahem-audit.yaml`:

```yaml
name: local/ahem-audit
description: "Parse Ahem audit log lines"
filter: "evt.Line.Labels.type == 'ahem' && JsonExtract(evt.Line.Raw, 'loggerName') == 'ahem.audit'"
onsuccess: next_stage
statics:
  - meta: log_type
    value: ahem_audit
  - meta: ahem_action
    expression: JsonExtract(evt.Line.Raw, "mdc.action")
  - meta: source_ip
    expression: JsonExtract(evt.Line.Raw, "mdc.clientAddress")
  - target: evt.StrTime
    expression: JsonExtract(evt.Line.Raw, "timestamp")
```

Scenario, `/etc/crowdsec/scenarios/ahem-bruteforce.yaml`:

```yaml
type: leaky
name: local/ahem-bruteforce
description: "Repeated failed Ahem sign-ins from one address"
filter: "evt.Meta.log_type == 'ahem_audit' && evt.Meta.ahem_action in ['LOGIN_FAILED', 'LOGIN_TOTP_FAILED', 'LOGIN_LOCKED', 'LOGIN_PROXY_MISMATCH', 'STEP_UP_FAILED', 'RATE_LIMITED'] && evt.Meta.source_ip not in ['', 'unknown']"
groupby: evt.Meta.source_ip
capacity: 5
leakspeed: "1m"
blackhole: 5m
labels:
  service: ahem
  remediation: true
```

A ban is only useful when `clientAddress` is the visitor. Without proxy forwarding it is your proxy, and banning it locks everyone out. A firewall ban on the host also does not stop traffic that arrives through a tunnel: there the ban has to be enforced by the tunnel provider.
