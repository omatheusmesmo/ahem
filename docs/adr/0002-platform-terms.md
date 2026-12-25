# ADR 0002: Platform terms of service, developer policies and compliance guardrails

- Status: Accepted (maintainer confirmed developer portal use-case descriptions and opt-in two-step MCP approval on 2026-12-17)
- Date: 2026-12-17
- Deciders: Matheus (maintainer)
- Scope: X, LinkedIn, Instagram (Meta), YouTube (Google)
- Updated by: [ADR 0005: Multi-user isolation](0005-multi-user-isolation.md) (2026-12-21), which replaces the single-maintainer scope
- Related: [ADR 0001: Platform capabilities](0001-platform-capabilities.md), [Developer apps checklist](0001-developer-apps-checklist.md), [AGENTS.md](../../AGENTS.md)

## Context

Ahem is a self-hosted social publishing service operated by a single maintainer for the maintainer's own accounts. It drafts, schedules, publishes and tracks metrics across X, LinkedIn, Instagram and YouTube through one core, with a REST API, an MCP server, a Web UI and a CLI.

Breaking a platform's Developer Policy, API Terms of Use or Community Guidelines can get the developer app revoked or the connected personal or brand accounts permanently restricted or banned. Before writing the network adapters (`#18`-`#26`, `#28`-`#31`) or the publication engine (`#9`), issue `#45` audited the official terms and policies of all four networks and translated every binding obligation into product rules, code guardrails, configuration defaults and manual operational steps.

Where an issue's earlier scope conflicted with or omitted a platform requirement, this ADR governs and the affected issues are updated accordingly.

## How to read this document

- Every rule cites an official page of the network, with the document's `Last updated` / `Last revised` date (when printed) and the date read (`2026-12-17`).
- Anything that could not be fetched directly or lacked an authoritative numeric statement in official docs is marked **Unconfirmed**, along with what was tried.
- Third-party search summaries are marked as supporting context only and are never treated as primary compliance authority.
- All product decisions apply to Ahem's intended deployment model: **single maintainer, own accounts only, human approval required before outward publishing**. Multi-tenant SaaS and public sign-up are explicitly out of scope and would trigger App Review, Business Verification and additional data-protection duties on every platform.

**Update (ADR 0005).** An operator may invite a few people they trust onto one instance. The "own accounts only" rules below then apply to each user with their own accounts: every user brings their own developer app for X, YouTube and (by default) Instagram, only LinkedIn may use a shared instance app, approval by a human stays mandatory, and no metric or token of one user is aggregated with or shown to another. Until the content tables have owners (parts 2 and 3 of #85), users of one instance share content and accounts, so no other person connects an account before then.

---

## Product-wide baseline (applies to all networks)

1. **Human-in-the-loop approval before publish**: Default AI agent keys are at most `editor` and can only draft and schedule (`DRAFT` / `SCHEDULED`). An `approver` human must explicitly review the exact text, media and schedule slot (plus any required platform notice such as YouTube ToS Sec 9.1) and move the publication to `APPROVED` before the scheduler publishes (`#9`). Explicit approval may be performed through the Web UI (`#17`), the CLI (`#14`), the REST API (`#10`), or opt-in MCP (`#15`, gated by `ahem.mcp.allow-approval=true`, default `false`, requiring an `approver` API key and a two-step confirmation where `approve_publication` checks a content-bound `confirmationHash` after the human confirms the preview in chat). Autonomous unattended approval or posting is prohibited.
2. **Official documented APIs only**: Zero web scraping, zero private/undocumented endpoints, zero headless browser automation, zero password storage for social accounts.
3. **Zero engagement automation (product exclusion)**: Ahem does **not** implement automated likes/reactions, automated follows/unfollows, automated replies or comments on other users' posts, automated @mentions to solicit engagement, automated reposts/retweets of third-party content, automated direct messages, hashtag/trend hijacking, or pay-to-engage/engagement-pod features. Any reply in Ahem is strictly the author's own subsequent item inside their own planned X thread (`#18`).
4. **One developer app per network per use case**: Used strictly with the accounts of the person who registered it, except a shared LinkedIn app as ADR 0005 allows (and the separate Community Management app LinkedIn mandates). Never create extra apps or credentials to bypass rate limits, spending caps or quotas.
5. **Respect limits and policy rejections**: Honour `Retry-After` and platform rate-limit headers (`retry-after`, `x-rate-limit-reset`, quota resets). Never retry a request rejected for policy, spam, duplicate content or permission reasons.
6. **Conservative local publishing caps**: Enforce configurable per-account daily publishing caps well below documented platform ceilings so bugs or misbehaving scripts cannot trigger spam flags.

---

## Approval while scheduling (2026-12-22)

Issue `#301`: a person who holds the `approver` role should not have to schedule a publication and then approve it in a second step. Baseline rule 1 is unchanged: an `approver` human reviews the exact text, media and slot before the publication is sent. What changes is that one action can now be both the scheduling and that approval, under these conditions:

- **Web UI**: on the publication page, which shows the content next to the schedule form, the button of an `approver` reads **Schedule and approve**. Pressing it is the explicit approval. It asks for what an approval asks for: a fresh second factor, the calendar rules (with the same explicit override), the YouTube ToS Sec 9.1 notice with the Made for Kids acknowledgement, and the version that the page showed, so a publication that changed in between is not approved. An `editor` only schedules.
- **REST and CLI**: approval is never implied by the role. The caller asks for it (`"approve": true`, `ahem pub schedule --approve`), only an `approver` may, and the CLI asks for confirmation or `--yes`, like `ahem pub approve`. An API key can be in a script, where a side effect of scheduling would post without anybody having reviewed it, against LinkedIn API Terms Sec 3.1.26 and User Agreement Sec 8.2. The request is the same act as calling the approval endpoint, which that key could already do, so an `approver` key must still never be given to an agent or an unattended script.
- **MCP**: at first unchanged, extended on 2026-12-23 (below).
- **Other ways of setting a time** (calendar **Move**, editing, kit import, default time slots, composing) do not approve: they do not put the content in front of the person as a review.

The approval is the same one as before: same state transition, same rules and the same audit events (`PUBLICATION_APPROVED`, and `PUBLICATION_APPROVED_DUE` when it goes out after the cancel window), recorded with the caller and the time.

**MCP (2026-12-23, issue `#313`)**: `schedule_publication` accepts `approve` only when `ahem.mcp.allow-approval=true` (default `false`, where the argument is not offered, a call that sends it is refused and nothing changes). It keeps the two steps of `approve_publication`: the agent reads the publication with `get_publication`, shows the human the full preview (with the YouTube ToS Sec 9.1 notice and Made for Kids value when applicable) and the new date and time, and after explicit confirmation passes `approve` with the returned `confirmationHash`. The hash covers the state that was shown (content, status, current time, version), so a stale preview is refused. The new time is an argument of the same call and is not in the hash, which cannot prove what a human read in either case. Only an `approver` grant succeeds, the server schedules and approves in one transaction, and a refusal leaves nothing scheduled. There is no calendar override here. The audit events are the same. The `approver` credential in the agent is the same exception as for `approve_publication`: an owner accepts it only by turning the option on, with a client that asks before it runs a tool, never for an unattended agent.

**Moving an approved publication (2026-12-25, issue `#472`)**: the same action, asked for with approval, also gives an `APPROVED` publication a new time. The earlier approval is taken back and renewed at the new time in one transaction, under every condition above: the `approver` role, the confirmation (or the `confirmationHash` over MCP), the reviewed version, the calendar rules and the YouTube notice. The content is the one the person already approved and the new slot is confirmed in the same step, so baseline rule 1 holds. A refusal leaves the publication approved at its old time, and scheduling without asking for approval still refuses an approved publication. Over MCP, `unapprove_publication` takes an approval back for an `approver` key. It only stops a publication, so it does not depend on `ahem.mcp.allow-approval`.

**Moving a whole series (2026-12-25, issue `#474`)**: a series can be shifted by a number of days with its approvals kept only by an `approver` who confirms the preview that lists every publication with its old time, new time and status. The confirmation is bound to that preview, so a publication that changed since then stops the whole shift. The content is the one already approved, and the calendar rules, the limits and the audit events of an approval apply to the result. The YouTube notice and the Made for Kids value are shown for the YouTube publications that stay approved, and over MCP the same `ahem.mcp.allow-approval` switch gates it. Without the request, approved publications move and are left `SCHEDULED`; over MCP that takes an `approver` key, as taking one approval back does.

---

## 1. X (formerly Twitter)

### Documents read

| Document | Official URL | Last updated (on page) | Date read | Access status |
| --- | --- | --- | --- | --- |
| Developer Policy | https://docs.x.com/developer-terms/policy | Not printed | 2026-12-17 | Read in full |
| X API v2 Rate Limits | https://docs.x.com/x-api/fundamentals/rate-limits | Not printed | 2026-12-17 | Read |
| X API Media Introduction | https://docs.x.com/x-api/media/introduction | Not printed | 2026-12-17 | Read in full |
| X Automation Rules / Platform Manipulation / Synthetic Media | https://help.x.com/en/rules-and-policies/x-automation | Unconfirmed | 2026-12-17 | **Unconfirmed** directly (HTTP 403 Forbidden via automated fetch; `curl_cffi` unavailable) |

Supporting context only: search summary for `site:help.x.com` automation, manipulation and synthetic media rules matches the binding rules already stated verbatim in X's Developer Policy (`docs.x.com/developer-terms/policy`).

### Answers to the 10 questions

1. **App review and mode**:
   - Developer Policy ("Pay-Per-Use"): Pay-Per-Use access is designed for hobbyists, prototyping, early-stage projects and limited end-users with usage-based credits (`#18`). No separate enterprise review is required to connect the maintainer's own account via OAuth 2.0 PKCE once the developer account and app are created, provided the written use-case description is accurate.
   - Changing core use case requires updating the written description; X treats the use-case description as binding ("do not deviate materially from it").
2. **Automation limits**:
   - Developer Policy explicitly forbids: bulk, aggressive, high-volume or spammy automated actions; posting identical or substantially similar content across multiple accounts; and cross-posting duplicate spam.
   - Self-authored scheduled threads (e.g. daily original post + thread replies with slide/link) are permitted when explicitly approved by the account owner.
   - Per-account conservative daily cap default in Ahem (e.g. 10 threads / 30 posts per day) stays far below API limits (`#9`, `#18`).
3. **Forbidden actions**:
   - Developer Policy strictly prohibits automated engagement inflation ("pay-to-engage"), unsolicited mentions/replies, aggressive follow/unfollow churn, bulk liking/reposting, spam, and off-platform circumvention of user blocks/mutes.
   - Product rule: Ahem implements none of these; thread replies are strictly replies to the account owner's own just-published tweet id (`reply.in_reply_to_tweet_id` in `#18`).
4. **Rate limits and quotas**:
   - `POST /2/tweets`: 10,000 requests per 24 hours per app, 100 requests per 15 minutes per user (`https://docs.x.com/x-api/fundamentals/rate-limits`).
   - `GET /2/users/:id/tweets`: 10,000 requests per 15 minutes per app, 900 requests per 15 minutes per user.
   - Signals: response headers `x-rate-limit-limit`, `x-rate-limit-remaining`, `x-rate-limit-reset`, `x-app-limit-24hour-*`, `x-user-limit-24hour-*`; HTTP 429 includes RFC 7807 JSON (`limit_scope`, `limit_window`, `retry_after`) and `retry-after` header; HTTP 402 (`credits-depleted`) or 429 (`usage-capped`) for Pay-Per-Use budget/monthly caps (`#18`).
   - Circumvention: Developer Policy expressly forbids exceeding or circumventing rate limits, or creating multiple applications for one use case.
5. **Disclosure**:
   - Developer Policy requires express and informed user consent before posting or taking action ("Show exactly what will be published").
   - AI-generated media: `POST /2/tweets` provides `made_with_ai` boolean (`#18`, `#4`). Send only when `aiGenerated=true`. Direct Help Center text on `help.x.com` for Synthetic and Manipulated Media Policy is **unconfirmed** verbatim (HTTP 403), so Ahem surfaces `aiGenerated` explicitly during human review (`#17`) and transmits `made_with_ai`.
   - Paid partnerships / sponsorships: X has no dedicated write API field confirmed in this spike; if a publication is sponsored, disclosure must be included visibly in the post text by the author. **Unconfirmed** whether X requires an extra API header/flag for paid partnerships.
6. **Data**:
   - Developer Policy ("Content compliance"): if X Content (tweets, metrics/objects fetched from X) is stored off-X, it must be kept in sync when modified or deleted on X, and deleted within **24 hours** of an X or user deletion/revocation request. Never store X passwords. Do not store standalone geolocation data apart from the post.
   - In Ahem: OAuth tokens go exclusively through encrypted `CredentialVault` (`#6`, `#7`); on account disconnect (`DELETE /api/v1/accounts/{id}`), revoke/purge stored X tokens immediately and purge/unlink cached X metrics snapshots (`#29`). Note `non_public_metrics` is only kept by X for ~30 days (`#29`). Ahem only stores publication outcome metadata (`external_id`, `permalink`) and series metrics snapshots for the owner's own posts, and clears X API-sourced metrics on disconnect.
7. **Media**:
   - `https://docs.x.com/x-api/media/introduction`: `tweet_image` up to 5 MB; `tweet_video` up to 20 min / 512 MB (6h / 16 GB for Premium accounts, re-checked at tweet creation against posting user's entitlement with HTTP 403 on excess). Chunked upload supports up to 10,000 segments at max 8 MB per segment. Streamed from disk (`#18`). Copyright and lawful media ownership remain the maintainer's responsibility (`#17` human review).
8. **Credentials and apps**:
   - Developer Policy: "You may not register multiple applications for a single use case" - hard ceiling of max 3 apps strictly for dev / staging / prod environments of that same use case under one account. Never share API keys or use keys owned by someone else. Single-owner OAuth app only.
9. **Display and branding**:
   - Developer Policy Display Requirements: when rendering X Content or Sign in with X, display the author's X @handle, avatar and X logo, and follow X Brand Guidelines. In Ahem, the Web UI shows pre-publish drafts authored inside Ahem (not embedded external timelines) and after publishing displays a clickable permalink (`https://x.com/{handle}/status/{id}`) plus an X brand icon on account connection.
10. **Enforcement**:
    - Developer Policy: X may throttle, suspend or permanently revoke API keys, apps or the underlying developer/user accounts without prior notice for policy, spam or rate-limit violations, and require deletion of stored X Content within 24 hours.

### Proposed X Developer Portal use-case description (for Matheus to confirm)

> "Ahem is a private, self-hosted publishing tool operated exclusively by me for my own X account(s). It stores my pre-written original posts, threads, and local images/videos, lets me review and explicitly approve every post before scheduling, publishes only my approved threads via the official v2 Posts and Media endpoints (`tweet.write`, `media`), and reads performance metrics for my own posts (`tweet.read`, `users.read`) into my private analytics table. It has no multi-user onboarding, no scraping, and no automated likes, follows, reposts, replies to third parties, or direct messages."

---

## 2. LinkedIn

### Documents read

| Document | Official URL | Last updated (on page) | Date read | Access status |
| --- | --- | --- | --- | --- |
| LinkedIn API Terms of Use | https://www.linkedin.com/legal/l/api-terms-of-use | December 13th, 2022 | 2026-12-17 | Read (0-48,000 of 56,613 chars; covers Sec 1-8 core obligations) |
| LinkedIn Marketing API Program Terms | https://www.linkedin.com/legal/l/marketing-api-terms | July 25, 2025 | 2026-12-17 | Read (0-16,000 of 40,375 chars; vetting and scope restrictions) |
| LinkedIn User Agreement | https://www.linkedin.com/legal/user-agreement | Effective November 3, 2025 | 2026-12-17 | Read (0-32,000 of 32,954 chars) |
| Professional Community Policies | https://www.linkedin.com/legal/professional-community-policies | Not printed | 2026-12-17 | Read in full |
| Rate Limiting (Microsoft Learn) | https://learn.microsoft.com/en-us/linkedin/shared/api-guide/concepts/rate-limits | 2025-08-20 | 2026-12-17 | Read in full |
| Share on LinkedIn | https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/share-on-linkedin | Not printed in excerpt | 2026-12-17 | Read |
| Profile API | https://learn.microsoft.com/en-us/linkedin/shared/integrations/people/profile-api | 2026-04-30 | 2026-12-17 | Read in full |

### Answers to the 10 questions

1. **App review and mode**:
   - API Terms Sec 1.4 (Self-Serve API Program): Open self-serve products (`Sign In with LinkedIn using OpenID Connect` + `Share on LinkedIn`) allow apps helping Members augment their professional brand "for publishing, discussing and sharing content", strictly under `< 100,000` lifetime users, `< 100,000` daily calls, and not advertising. Needs an associated LinkedIn Page (`#19`, ADR 0001).
   - Marketing API Program Terms (`Community Management API` for `#31` analytics `r_member_postAnalytics`): Vetted program, requires a **separate app** with no other products, a registered legal organization, a verified business email and a verified Page. Unlikely for a solo developer (`#31` uses manual entry as primary path).
2. **Automation limits**:
   - **Critical tension resolved**: API Terms Sec 3.1.26 prohibits using the Content or APIs "to automate posting on the LinkedIn Services", and User Agreement Sec 8.2 prohibits using "bots or other unauthorized automated methods to access the Services... create, comment on, like, share, or re-share posts, or otherwise drive inauthentic engagement", while API Terms Sec 1.4 expressly permits self-serve apps "for publishing, discussing and sharing content".
   - **Guardrail reconciling Sec 1.4 vs Sec 3.1.26 / Sec 8.2**: Ahem **must never** act as an autonomous or unattended posting bot. Every LinkedIn publication MUST be explicitly created or reviewed in full by the Member and explicitly approved (`APPROVED` state by `approver` role) with an explicit scheduled timestamp before calling `POST /rest/posts` (`#9`, `#17`, `#19`, `#20`). Setting `ahem.approval.required=false` must **never** bypass human approval for LinkedIn (`#9` / `#19` enforcement). Avoid repetitive/spammy posts (Professional Community Policies: "Do not spam members or the platform... no gratuitously repetitive messages or similar content") via a conservative daily cap (default 5 posts/day per account).
3. **Forbidden actions**:
   - User Agreement Sec 8.2 and Professional Community Policies forbid: scraping/crawling/spidering (API Terms Sec 3.1.24), fake profiles/impersonation, automated likes/comments/reshares/invites, inauthentic engagement pods ("don't agree with others ahead of time to like or re-share each other's content"), contests/lotteries/giveaways, and promotional spam.
   - Product rule: Ahem implements none of these; Ahem only publishes original owner-approved posts and videos (`#19`, `#20`).
4. **Rate limits and quotas**:
   - `https://learn.microsoft.com/en-us/linkedin/shared/api-guide/concepts/rate-limits` (`2025-08-20`): Daily application and per-member quotas reset at **midnight UTC**; exceeding returns HTTP 429.
   - Exact per-endpoint numeric quotas are **not published** in documentation - LinkedIn exposes them only per-app inside the Developer Portal **Analytics** tab (**Unconfirmed** static numbers globally; must be inspected in Matheus's portal after app creation). Developer Admins receive an automated email warning at **75%** of daily app quota.
   - Development tier for Community Management API (`#31`): 500 calls/app/day, 100 calls/member/day, no `BATCH_GET` (confirmed in ADR 0001).
   - Circumvention: API Terms Sec 3.1.20 forbids creating multiple Applications for identical or largely similar usage to circumvent call limits.
5. **Disclosure**:
   - Professional Community Policies ("Be Trustworthy"): requires clear disclosure of synthetic or manipulated media depicting a person saying/doing something they did not, and clear conspicuous disclosure of sponsored/paid benefit endorsements (no undisclosed political ads).
   - LinkedIn Posts API offers no confirmed boolean field for AI disclosure (see ADR 0001); therefore, if `aiGenerated=true` on a LinkedIn publication, `#19`/`#20` must either trigger a reminder / manual disclosure checklist (`#27`) or ensure visible disclosure in commentary rather than silently hiding it. **Unconfirmed** whether LinkedIn plans a dedicated `POST /rest/posts` AI-label API field.
6. **Data**:
   - API Terms Sec 4.1-4.5 ("No Storing Any Content"): forbids storing LinkedIn Content except OAuth Access Tokens, permitted Member Tokens, and Profile Data with explicit consent.
   - Sec 4.3: Profile Data (`userinfo`) may only be refreshed **when the Member is actively using the app**, not on an unattended background schedule.
   - Sec 4.4 / 4.5: Must delete all stored LinkedIn tokens and Profile Data **immediately** on user disconnect/deletion request, agreement termination, breach or cessation of operation.
   - In Ahem: only encrypted OAuth tokens (`#6`), Member person URN/display name (refreshed only on connect or explicit user health check), and publication URN/permalink (`#19`) are stored; disconnect (`DELETE /api/v1/accounts/{id}`) deletes them immediately. Because Sec 4 restricts storing LinkedIn analytics Content outside Marketing API approvals, manual metrics entry by the Member (`#31`, `#28`) is the primary compliant path.
7. **Media**:
   - Uploaded documents (PDF <= 100 MB, <= 300 pages per ADR 0001) and native videos (MP4 multipart up to documented size/duration limits, `#20`) are streamed directly to LinkedIn's upload URLs (`#19`, `#20`). No copyright/third-party unauthorized media (`#17` human review). Exact video duration/aspect limits are confirmed in `#20` docs check.
8. **Credentials and apps**:
   - API Terms Sec 3.1.20: One Application for posting (`Share on LinkedIn` + `Sign In with LinkedIn using OpenID Connect`). Never create a second identical app for more quota.
   - Exception from ADR 0001: Community Management API (`#31`) may **not** coexist with other products on the same app, so if ever applied for by an organization, it uses a dedicated separate app. Self-serve app tokens last ~60 days without a refresh token (`#19`).
9. **Display and branding**:
   - API Terms Sec 6.1: LinkedIn Brand Features may only be used inside the app to identify the LinkedIn integration (e.g. "Connect LinkedIn" button / network badge); any external marketing or app naming using LinkedIn marks requires prior written approval from `Trademark@LinkedIn.com`. App name must never contain "LinkedIn" or "Microsoft" marks (ADR 0001 App B note).
10. **Enforcement**:
    - API Terms Sec 7 & Termination + User Agreement: LinkedIn can throttle, suspend or revoke app access and Member accounts immediately upon violation; Sec 7.1.d requires developers to report any security incident affecting LinkedIn data within **24 hours** to `security@linkedin.com`.

**Added on 2026-12-22.** LinkedIn API Terms of Use section 2.2 says "do not require your Users to obtain their own Access Credentials to use your Application" (https://www.linkedin.com/legal/l/api-terms-of-use, last revised 2022-12-13, checked 2026-12-22, Confirmed). This ADR did not record the clause. It supports the shared instance app for invited users ([ADR 0005](0005-multi-user-isolation.md)). How it applies to self-hosted operators who each register an app is not stated anywhere (Unconfirmed). The question it raises for the rule that every user brings their own developer app: does it forbid asking an invited user to register a LinkedIn app? The decisions of this ADR and of ADR 0005 stand until the live tests of ADR 0008 or a later ADR change them. See [ADR 0008](0008-connecting-accounts.md).

### Proposed LinkedIn Developer Portal use-case description (for Matheus to confirm)

> App A (Posting - required): "Ahem is a private, self-hosted personal publishing workspace for my own LinkedIn account (`w_member_social`, `openid`, `profile`). I author my own PDF document posts and native videos locally, explicitly review and approve every post and schedule slot in the UI, and Ahem submits only my approved posts via the official versioned Posts, Documents and Videos APIs. No automated engagement, scraping, third-party onboarding, or unattended bot posting is performed."
>
> App B (Community Management Analytics - optional, only if an eligible organization applies): "Separate read-only analytics integration for my own authorized member posts (`r_member_postAnalytics`) to record post performance snapshots alongside manually tracked content series metrics."

---

## 3. Instagram (Meta)

### Documents read

| Document | Official URL | Last updated (on page) | Date read | Access status |
| --- | --- | --- | --- | --- |
| Meta Platform Terms | https://developers.facebook.com/terms/ | 2026-02-03 (PT: 3 de fevereiro de 2026) | 2026-12-17 | Read (0-32,000 of 49,284 chars, served in Portuguese) |
| Meta Developer Policies | https://developers.facebook.com/devpolicy/ | 2026-12-01 (PT: 1º de dezembro de 2026) | 2026-12-17 | Read in full (served in Portuguese) |
| Instagram Platform Overview | https://developers.facebook.com/docs/instagram-platform/overview | 2026-10-29 | 2026-12-17 | Read (lines 1-250 of 349, served in Portuguese) |
| Instagram Content Publishing | https://developers.facebook.com/docs/instagram-platform/content-publishing | 2026-10-20 | 2026-12-17 | Read (lines 1-250 of 521, served in Portuguese) |
| Instagram Terms of Use | https://help.instagram.com/581066165581870 | Unconfirmed | 2026-12-17 | **Unconfirmed** directly (returned 11-char "Help Center" shell via automated fetch) |

Supporting context only: search results for Instagram Terms of Use confirm zero tolerance for scraping, password sharing, headless browser automation, auto-likes, auto-follows and cold DMs; all developer rules are covered directly in Meta Platform Terms and Meta Developer Policies.

### Answers to the 10 questions

1. **App review and mode**:
   - Instagram Platform Overview (`2026-10-29`): **Standard Access** (Development mode with the maintainer's own Business/Creator Instagram account added as a tester/role) is sufficient to publish and read insights for accounts owned or managed by the app's own admins/testers. **Advanced Access** (App Review + Business Verification) is required only if granting access to external/third-party Instagram accounts.
   - Meta Platform Terms Sec 3.a.vii: If core functionality or Platform Data usage changes materially, re-submit App Review before shipping (applicable if ever moving beyond personal Standard Access).
   - Non-professional (Personal) Instagram accounts cannot publish via the API and are rejected at connect time (`#23`).
2. **Automation limits**:
   - Instagram Content Publishing (`2026-10-20`): Official scheduled container publishing is a core supported feature for Business/Creator accounts via `POST /{ig-user-id}/media` + `POST /{ig-user-id}/media_publish`.
   - **Documentation limit discrepancy found**: The top Limits section documents **100 API-published posts per 24 hours** and **400 media containers per 24 hours** (containers expire after 24 hours), whereas the Carousel Limitations subsection (further down the same page) still mentions **50 posts per 24 hours** (`10` items per carousel in older text vs up to `20` items noted later; Ahem `#24` limits carousels to 2-10 JPEG slides). To stay safely inside both numbers, Ahem enforces a conservative daily default cap (e.g. `10` posts/day) and checks `GET /{ig-id}/content_publishing_limit` before creating containers (`#24`, `#25`).
   - Duplicate/spam cross-posting: Meta Developer Policies forbid inauthentic coordinated behavior and spam; every post requires explicit human approval (`#9`, `#17`).
3. **Forbidden actions**:
   - Meta Developer Policies Sec 2.7: Strictly prohibits buying, selling or exchanging likes, shares, followers, comments or artificial engagement. Sec 6: Prohibits using Instagram Platform merely to back up/display user content or manage relationships without explicit permission, and prohibits scraping or unauthorized automation.
   - Product rule: Ahem never automates likes, comments, follows or cold DMs; it only publishes carousels (`#24`) and Reels (`#25`) and reads owner insights (`#30`).
4. **Rate limits and quotas**:
   - Publishing quota: 100 (or 50 per carousel subsection) published posts / 24h; 400 containers / 24h; check via `GET /{ig-user-id}/content_publishing_limit` (`#23`, `#24`, `#25`).
   - Graph API rate limits: errors `4`, `17`, `32`, `613` indicate throttling/rate limit (`Retryable` honouring numeric or HTTP-date `Retry-After` and the maximum `estimated_time_to_regain_access` in `X-Business-Use-Case-Usage`, `#23`, `#25`). Error `190` = token error (`NEEDS_REAUTH`).
   - Circumvention: Meta Platform Terms strictly forbid evading rate limits or creating duplicate apps to bypass quotas.
5. **Disclosure**:
   - Meta Developer Policies Sec 1.7: App must obtain explicit consent from the user before publishing on their behalf (`#17` human approval).
   - AI-generated media: `#24` and `#25` pass `is_ai_generated=true` only when `aiGenerated=true` (`#4`, ADR 0001). Note: ADR 0001 marks live visual rendering of the "AI info" badge on a private test Reel as still needing a one-time live verification (`#25`); fallback manual task (`#27`) opens if the API rejects the parameter.
   - Paid partnerships / branded content: Meta's content publishing API supports branded content tags only with specific permissions/flows (**Unconfirmed** in scope for `#24`/`#25`); Ahem expects maintainer sponsorship disclosures in the caption when applicable.
6. **Data**:
   - Meta Platform Terms Sec 3.d: Must delete all Platform Data (tokens, profile metadata, fetched insights) **immediately** when requested by the user, when no longer necessary for the consented purpose, upon ceasing app operation, or when required by Meta.
   - Meta Platform Terms Sec 6: Maintain administrative, physical and technical security safeguards (Ahem encrypts tokens at rest in `CredentialVault` `#6`, serves secrets only in memory as `Secret`, no Meta passwords ever collected). Report security incidents promptly.
   - **28-day unused permission rule**: Meta Platform Terms Sec 7.e.iii states Meta may suspend or revoke unused permissions or APIs after **28 days** of inactivity. Documented for operations: if Ahem goes quiet for >28 days, verify permissions / health before scheduling.
7. **Media**:
   - Content Publishing (`2026-10-20`): Media URLs (`image_url`, `video_url`, `cover_url`) **must be hosted on a publicly accessible HTTPS server** at publish time so Meta's cURL fetcher can download them (directly motivating Ahem's `#21` public media gateway with HMAC-signed URLs, 15-minute default TTL, `Cache-Control: private, no-store`, `X-Robots-Tag: noindex`, active only while `PUBLISHING`). Instagram Reel video and cover URLs use a 25-hour token lifetime to span Meta's 24-hour container expiry, but still stop serving as soon as the publication leaves `PUBLISHING` (`#25`).
   - Images: **JPEG only** (`#22` transcodes PNG/WebP to JPEG). Videos/Reels: MP4/MOV, H.264/HEVC, AAC audio, 3s-15min, max 300 MB (`#25`).
8. **Credentials and apps**:
   - One Meta developer app in Development / Standard Access mode with only the maintainer's own Business/Creator account(s) added as testers/roles (`#23`). Never share app secret or tokens; long-lived tokens refresh before 60-day expiry (`#23`).
9. **Display and branding**:
   - Meta Platform Terms require complying with Meta Brand Guidelines when showing Instagram marks/icons in connection flows or UI; never alter Meta trademarks or imply Meta endorsement.
10. **Enforcement**:
    - Meta Platform Terms Sec 7: Meta can audit apps, throttle, suspend unused permissions (>28 days), revoke access tokens, disable apps or suspend Instagram/Meta accounts immediately for policy violations or unaddressed security issues.

### Unified Login (added 2026-12-24)

For apps created now ([ADR 0001](0001-platform-capabilities.md)), the permissions are `instagram_basic`, `instagram_content_publish` and `instagram_manage_insights`, and the token is a Business Integration System User access token owned by the business portfolio. Every rule above applies unchanged. Meta always puts `instagram_manage_messages` in such a configuration: Ahem never calls a messaging endpoint and subscribes to no webhook. The other default permissions (`instagram_manage_comments`, `ads_management`, `ads_read`) are removed from the configuration by the owner. Disconnect purges the stored token and data; Ahem does not revoke it at Meta, so the owner removes the app from the business portfolio to end it there.

### Proposed Meta Developer Portal use-case description (for Matheus to confirm)

> "Self-hosted single-user publishing and insights tool for my own professional (Business/Creator) Instagram account(s). Operated strictly by me in Standard Access / Development mode: publishes my pre-approved JPEG carousels and Reels via temporary signed media URLs (`instagram_business_content_publish`, `instagram_business_basic`) and retrieves insights (`instagram_business_manage_insights`) for my own published posts. No external users, no scraping, and no engagement automation."

---

## 4. YouTube (Google)

### Documents read

| Document | Official URL | Last updated (on page) | Date read | Access status |
| --- | --- | --- | --- | --- |
| YouTube API Services Terms of Service | https://developers.google.com/youtube/terms/api-services-terms-of-service | Not printed | 2026-12-17 | Read (0-32,000 of 39,421 chars) |
| YouTube API Services Developer Policies | https://developers.google.com/youtube/terms/developer-policies | Not printed | 2026-12-17 | Read in full (56,893 chars) |
| Google API Services User Data Policy | https://developers.google.com/terms/api-services-user-data-policy | February 15, 2024 | 2026-12-17 | Read in full (13,042 chars) |
| YouTube API Services Branding Guidelines | https://developers.google.com/youtube/terms/branding-guidelines | 2026-12-15 UTC | 2026-12-17 | Read in full (10,170 chars) |
| YouTube Data API Quota Calculator | https://developers.google.com/youtube/v3/determine_quota_cost | Not printed | 2026-12-17 | Read in full (2,614 chars) |

### Answers to the 10 questions

1. **App review and mode**:
   - ADR 0001 + Google Personal OAuth mode: Choosing **Personal** user type at Google Cloud project creation lets the creating Google Account authorize YouTube Data API v3 (`youtube.upload`, `youtube.readonly`, optional `yt-analytics.readonly`) without unverified-app warnings or 7-day refresh token expiry (though restricted strictly to the creator's Google Account; fallback is External + In Production, which requires OAuth verification if requesting sensitive/restricted scopes for third parties, not needed for personal single-user use unless restricted scopes demand it - note Google API Services User Data Policy requires requesting only minimal scopes actually used, "don't future-proof").
   - Since 2026-11-02 (ADR 0001 / `#26`), uploads from unaudited API projects are no longer locked to `private`; compliance audit is only required if requesting a quota increase above defaults.
2. **Automation limits**:
   - YouTube Developer Policies Sec III.F / III.I: Forbids scraping and forbids automating uploads or actions **without the user's prior, specific and express consent**. Scheduled/approved uploads of the user's own videos are permitted (`#26`). Repetitive spam/duplicate uploads violate YouTube Community Guidelines; Ahem caps daily uploads conservatively (default e.g. 5 uploads/day per channel, well below 100/day API limit).
3. **Forbidden actions**:
   - YouTube Developer Policies Sec III.F / III.I: Strictly forbids incentivizing views, likes, comments or subscriptions, fake engagement, mass-commenting, or scraping YouTube pages/feeds.
   - Product rule: Ahem implements none of these; it only uploads the owner's Shorts and videos (`#26`) and reads the owner's video/channel analytics (`#29`).
4. **Rate limits and quotas**:
   - Quota Calculator (`determine_quota_cost`): Two quota buckets resetting at **midnight Pacific Time**:
     - `videos.insert`: **1 unit** per call from the **100 uploads/day** bucket (100/minute per project).
     - General pool: **10,000 units/day** (`thumbnails.set` = 50 units, `videos.list` = 1 unit, `channels.list` = 1 unit).
   - ToS Sec 15 & Developer Policies Sec III.D.1: Never exceed or circumvent quota; **strictly 1 API Project per API Client** ("you must create exactly one (1) API Project for that API Client"). On `quotaExceeded`, back off until after next Pacific midnight (`#26`).
5. **Disclosure**:
   - **ToS Sec 9.1 Required Upload Notice (binding UI requirement)**: Any UI triggering a YouTube upload must visibly display:
     `"By clicking 'upload,' you certify that the content you are uploading complies with the YouTube Terms of Service (including the YouTube Community Guidelines) at https://www.youtube.com/t/terms. Please be sure not to violate others' copyright or privacy rights."`
     In Ahem (`#17`, `#26`, `#14`, `#15`), display this exact notice in the approval / upload confirmation UI, CLI summary, REST docs and opt-in MCP approval preview for YouTube publications!
   - **ToS Sec 9.1 Made for Kids requirement**: Must either let the user explicitly designate `selfDeclaredMadeForKids` before upload OR notify them immediately after upload to set it in YouTube desktop/Studio (`#17`, `#26`, `#15`). Do not hardcode `selfDeclaredMadeForKids=false` silently without explicit publication/series confirmation shown at approval time.
   - **Synthetic media (`status.containsSyntheticMedia`)**: `#26` sends `true` when `aiGenerated=true` (`#4`).
   - **Paid promotion (`paidProductPlacementDetails.hasPaidProductPlacement`)**: Explicit boolean sent on `videos.insert` (`#26`, since 2026-11-16 no longer defaults to `false`).
   - **Developer Policies Sec III.C**: Never alter, truncate or append to user-supplied video title or description without explicit consent; respect API limits (title <= 100 chars, description <= 5,000 chars) by rejecting over-limit inputs cleanly at API/UI validation rather than silently truncating.
6. **Data**:
   - **Developer Policies Sec III.A (Privacy & ToS links + revocation disclosure)**: Must provide accessible links to YouTube Terms of Service (`https://www.youtube.com/t/terms`) and Google Privacy Policy (`http://www.google.com/policies/privacy` / `https://policies.google.com/privacy`), and inform users they can revoke access via Google Security settings (`https://security.google.com/settings/security/permissions`). Surface these on Ahem's Accounts page (`#17`) and docs.
   - **Developer Policies Sec III.E.1**: Never download, backup, cache or store YouTube audiovisual content retrieved from YouTube. (Ahem stores only the user's own local source media files uploaded *into* Ahem before publishing.)
   - **Developer Policies Sec III.E.2**: Never aggregate API Data across different content owners or derive insights into YouTube's business; clearly disclose any client-computed/derived values (`#28` `saves_per_1000` / ratios must be explicitly labelled as Ahem-derived).
   - **Developer Policies Sec III.E.4 (Retention & 30-day reconfirmation)**:
     - Auth tokens may stay stored as long as active consent exists.
     - Video statistics / Analytics ("Authorized Data") may be stored **longer than 30 days ONLY if** the client verifies every **30 days** that authorization has not been revoked and the video has not been deleted. Otherwise refresh or delete within **30 calendar days**.
     - Non-Authorized / other API Data: max **30 calendar days** retention.
     - On user deletion request: delete within **7 calendar days**.
   - **Developer Policies Sec III.D.2 (Revocation deletion)**: When the user disconnects an account in Ahem (`DELETE /api/v1/accounts/{id}`), programmatically revoke the Google OAuth token immediately and delete all stored YouTube Authorized Data (tokens, cached YouTube channel/metrics data) within **7 calendar days** (and immediately in Ahem); for external revocation detected via recheck/`invalid_grant`, purge within **30 calendar days**.
   - **Google API Services User Data Policy (`2024-02-15`)**: Minimal scopes, Limited Use (owner data used solely to provide Ahem's user-facing publishing/analytics features), encryption in transit (HTTPS) and at rest (`#6` AES-256-GCM).
7. **Media**:
   - Shorts up to 3 min (9:16 or square), long video (16:9), optional custom thumbnail up to 50 MB (ADR 0001 / `#26`). Uploaded via resumable session directly from disk (`FileChannel` region streaming). User certifies copyright/Community Guidelines compliance under ToS Sec 9.1.
8. **Credentials and apps**:
   - Developer Policies Sec III.D.1: **Strictly 1 API Project per API Client** ("you must create exactly one (1) API Project for that API Client") and **never embed API Credentials in open source repositories** (Ahem reads client id/secret exclusively from external env/config, never commits them).
   - **Developer Policies Sec III.D.4 (90-day inactivity rule)**: An API Project inactive for **90 consecutive days** may have its quota or credentials disabled/curtailed; noted in operational checklist and ADR re-read schedule.
9. **Display and branding**:
   - YouTube Branding Guidelines (`2026-12-15 UTC`):
     - Never use "YouTube", "YT" or variants in Ahem's application name or overall description (`ahem` conforms; may say "for YouTube").
     - Use official small-use YouTube Icon (`>= 12px` height) or YouTube Logo (`>= 20px` height) for YouTube Data API implementations; never alter logo colors, keep clear space `>=` internal triangle size, put on solid high-contrast background, and never make it the most prominent element on the page.
     - Every YouTube logo/icon shown in the UI **must be clickable and link back** to YouTube content (e.g. uploaded video/channel) or a YouTube component of Ahem.
10. **Enforcement**:
    - YouTube API ToS & Developer Policies: Google can throttle, disable quota (`quotaExceeded` / 90-day inactivity revocation), suspend API credentials, or terminate Google/YouTube accounts for ToS/policy/User Data Policy violations.

**Added on 2026-12-22.** Google may delete an idle OAuth client: "Google reserves the right to delete unused OAuth clients if the client is inactive for at least 6 months." (https://developers.google.com/identity/protocols/oauth2/policies, checked 2026-12-22, Confirmed). See [ADR 0008](0008-connecting-accounts.md).

**Added on 2026-12-23.** [ADR 0008](0008-connecting-accounts.md) (2026-12-22) also lets a person enter the client id and client secret of their own developer app in the web UI, where they are stored encrypted in the vault. Environment variables keep working. Where this document says that credentials come only from environment variables or external configuration (the "Credentials and apps" item above and the compliance matrix), ADR 0008 applies. They are still never committed to the repository.

### Proposed Google Cloud / YouTube OAuth consent description (for Matheus to confirm)

> "Ahem is a private, self-hosted publishing tool running under my own Personal Google Cloud project (`youtube.upload`, `youtube.readonly`, optional `yt-analytics.readonly`). It lets me review, approve, upload and schedule my own YouTube Shorts and long-form videos with explicit disclosure flags (`containsSyntheticMedia`, `selfDeclaredMadeForKids`, `hasPaidProductPlacement`), and collect performance metrics for my own channel/videos into my private analytics table. No external users, no multi-tenant hosting, no scraping, and no engagement automation."

---

## Compliance Matrix

| Rule | Network | Official source | Ahem enforcement |
| --- | --- | --- | --- |
| Official documented REST endpoints only; no scraping, crawlers, or browser automation | All | X Dev Policy; LinkedIn API Terms Sec 3.1.24; Meta Dev Policies; YouTube Dev Policies Sec III.F | Architectural rule in `AGENTS.md`; declarative `quarkus-rest-client-jackson` clients only (`#18`-`#26`, `#29`-`#31`) |
| No engagement automation (likes, follows, replies to others, mentions, DMs, fake engagement) | All | X Dev Policy; LinkedIn User Agreement Sec 8.2 & Community Policies; Meta Dev Policies Sec 2.7; YouTube Dev Policies Sec III.I | Product boundary rule in `AGENTS.md`; Ahem implements only owner posts + owner thread self-replies (`#18`) |
| Explicit human review and approval before publishing (reconciles LinkedIn Sec 3.1.26 & X/Meta/YouTube consent) | All (mandatory for LinkedIn) | X Dev Policy (consent); LinkedIn API Terms Sec 1.4 & 3.1.26, User Agreement Sec 8.2; Meta Dev Policies Sec 1.7; YouTube Dev Policies Sec III.I | Publication engine approval gate (`#9`: `APPROVED` status, `approver` role `#5`, Web UI `#17`, CLI `#14`, REST `#10` (also as an explicit part of scheduling, see the 2026-12-22 section), or opt-in 2-step MCP `#15` with `ahem.mcp.allow-approval=false` default, `approver` key and content-bound `confirmationHash`); LinkedIn adapter must reject bypassing `ahem.approval.required` (`#9`, `#19`, `#20`) |
| Conservative per-account daily publishing caps below documented limits | All | X Rate Limits; LinkedIn Rate Limits (`2025-08-20`); Meta Content Publishing (`2026-10-20`); YouTube Quota Calculator | Config defaults enforced by engine/adapters before publish (`#9`, `#18`-`#20`, `#24`-`#26`, e.g. X: 30/day, LinkedIn: 5/day, Instagram: 10/day, YouTube: 5/day) |
| Honour `Retry-After` & rate-limit reset headers; never circumvent limits or retry policy rejections | All | X Dev Policy & Rate Limits; LinkedIn Rate Limits; Meta Error Handling; YouTube API ToS Sec 15 | `PublisherPort` maps 429 (`Retryable` honouring `Retry-After` / reset timestamp / PT midnight) and maps policy/duplicate/400/403 rejections to `Fatal` or `NeedsAttention`, never `Retryable` (`#9`, `#18`-`#20`, `#23`-`#26`); Instagram also uses the maximum BUC reset estimate when present |
| One developer app per network per user, used with that user's own accounts (shared app only for LinkedIn, ADR 0005); never commit API credentials | All (LinkedIn App B exception) | X Dev Policy (1 use case, <=3 env apps); LinkedIn API Terms Sec 3.1.20; Meta Platform Overview; YouTube Dev Policies Sec III.D.1 | `AGENTS.md` operational rule; credentials strictly via env vars (`AHEM_NETWORKS_*`) and never in repo (`#7`); LinkedIn App B allowed only for separate Community Management org app per ADR 0001 (`#31`) |
| Encrypt OAuth tokens at rest; never collect social network passwords; report security incidents | All | X Dev Policy; LinkedIn API Terms Sec 4 & 7.1.d (24h); Meta Platform Terms Sec 6; Google User Data Policy | `CredentialVault` AES-256-GCM + `Secret` wrapper (`#6`, `#7`); OAuth authorization code flow only; manual incident runbook (`#35` / ops: LinkedIn 24h to `security@linkedin.com`) |
| Immediate token/data purge on account disconnect | All | X Dev Policy (<=24h); LinkedIn API Terms Sec 4.4-4.5 (immediate); Meta Platform Terms Sec 3.d (immediate); YouTube Dev Policies Sec III.D.2 (revoke + delete <=7d / <=30d) | `DELETE /api/v1/accounts/{id}` revokes when supported (Google, X) and immediately deletes credentials, profile cache and platform-sourced metrics snapshots (`#7`, `#26`, `#29`-`#31`) |
| Explicit AI-generated media disclosure flag (`aiGenerated`) | X, Instagram, YouTube, LinkedIn | X `made_with_ai`; Instagram `is_ai_generated`; YouTube `containsSyntheticMedia` & Community Policies; LinkedIn Community Policies | Explicit per-publication boolean `aiGenerated` default `false` (`#4`), shown in UI review (`#17`), sent to X (`#18`), Instagram (`#24`/`#25`, fallback manual task `#27`), YouTube (`#26`); manual caption disclosure/reminder for LinkedIn (`#19`, `#20`, `#27`) |
| Public media URLs only while actively publishing, HTTPS, non-indexable, expiring | Instagram | Instagram Content Publishing (`2026-10-20`); Meta Platform Terms Sec 6 | Public media gateway (`#21`): HMAC-signed URL, 15m default TTL (25h for Reel video/cover processing only), checks `PUBLISHING` state, `Cache-Control: private, no-store`, `X-Robots-Tag: noindex`, HTTPS startup warning |
| LinkedIn commentary escaping, 3000-char limit & active-session profile refresh only | LinkedIn | Share on LinkedIn; Profile API (`2026-04-30`); LinkedIn API Terms Sec 4.3 | Little-text reserved-char escaper and length check (`#19`); `userinfo` fetched only at connect or user-triggered health check, never background cron (`#19`) |
| Instagram Business/Creator check, `content_publishing_limit` pre-check & 100/50 post cap guard | Instagram | Instagram Platform Overview (`2026-10-29`); Content Publishing (`2026-10-20`) | Reject personal accounts at connect (`#23`); query `/{ig-id}/content_publishing_limit` before container creation (`#24`, `#25`); local cap <=10/day stays well below 50-post subsection limit |
| Monitor 28-day unused permission pruning (Meta) & 90-day project inactivity (YouTube) | Instagram, YouTube | Meta Platform Terms Sec 7.e.iii; YouTube Dev Policies Sec III.D.4 | Documented in operational runbook & account health hints (`#23`, `#26`, `#35`) |
| YouTube ToS Sec 9.1 Required Upload Notice & `Made for Kids` confirmation | YouTube | YouTube API ToS Sec 9.1 | Web UI approval/upload confirmation displays exact Sec 9.1 certification text and `selfDeclaredMadeForKids` designation (`#17`, `#26`); CLI (`#14`), opt-in MCP preview (`#15`) and REST docs surface notice and require explicit flag |
| YouTube `paidProductPlacementDetails.hasPaidProductPlacement` explicit boolean & unmodified title/description | YouTube | YouTube Data API v3 revision (`2026-11-16`); YouTube Dev Policies Sec III.C | Explicitly send `hasPaidProductPlacement` (`#26`); reject >100 char titles or >5000 char descriptions at API layer instead of silently truncating (`#26`) |
| YouTube ToS/Privacy/Revocation links & Branding Guidelines (`>=12px` icon / `>=20px` logo, clickable, no "YT" in app name) | YouTube | YouTube Dev Policies Sec III.A; Branding Guidelines (`2026-12-15`) | Accounts & UI screens link to YouTube ToS, Google Privacy Policy and `security.google.com` permissions revocation; clickable small-use icon >=12px (`#17`) |
| YouTube metrics 30-day auth/video reconfirmation & clear disclosure of derived metrics (`saves_per_1000`) | YouTube, All | YouTube Dev Policies Sec III.E.2 & Sec III.E.4 | Scheduled reconfirmation every <=30 days for YouTube accounts/videos with retained Authorized Data (delete if revoked/deleted, `#26`/`#29`); CSV & API clearly mark computed columns (`#28`) |
| No public multi-tenant SaaS, ad buying, standalone geolocation storage, or YouTube video downloading | All | X Dev Policy; LinkedIn API Terms Sec 1.4; Meta Platform Overview; YouTube Dev Policies Sec III.E.1 | **Not applicable because Ahem does not do this** (self-hosted, invitation-only tool, users own source media before upload, no geo storage, no ads API) |

---

## Summary of issue corrections from `#45` (checked 2026-12-17)

The following open issues received a `## Corrections from the platform terms spike (#45, checked 2026-12-17)` block so their acceptance criteria and defaults match the matrix above:

- **`#9` (Publication engine)**: Added configurable conservative daily per-account publishing cap defaults, explicit non-retry rule for policy/spam/duplicate rejections (`Fatal` or `NeedsAttention`), and requirement that `ahem.approval.required=false` never bypasses approval for LinkedIn.
- **`#15` (MCP server)**: Added opt-in two-step `approve_publication(id, confirmationHash)` tool gated behind `ahem.mcp.allow-approval=true` (default `false`) and `approver` role, requiring a content-bound `confirmationHash` plus full preview (text, media, schedule, `aiGenerated`, YouTube Sec 9.1 certification notice and `selfDeclaredMadeForKids` confirmation) and explicit human confirmation in chat.
- **`#17` (Web UI)**: Added YouTube ToS Sec 9.1 required certification notice and `Made for Kids` confirmation in upload/approval dialog, YouTube ToS / Google Privacy Policy / permissions revocation links on Accounts screen, and YouTube Branding Guidelines (`>= 12px` clickable icon).
- **`#18` (X adapter)**: Added default conservative daily cap (`30` posts/day), explicit policy-rejection non-retry check, and token/X-data cleanup on disconnect.
- **`#19` (LinkedIn document adapter)** and **`#20` (LinkedIn video adapter)**: Reconciled Sec 3.1.26 via mandatory human approval gate (`ahem.approval.required` cannot be disabled for LinkedIn), added Sec 4.3 active-session-only profile refresh, conservative daily cap (`5` posts/day), immediate disconnect purge, and manual AI/paid disclosure check (`#27`).
- **`#23` (Instagram OAuth)**, **`#24` (Instagram carousel)**, **`#25` (Instagram Reel)**, **`#30` (Instagram insights)**: Noted the 100 vs 50 posts/24h doc discrepancy (enforcing conservative `10` posts/day default + `content_publishing_limit` pre-check), immediate Platform Data purge on disconnect, and 28-day unused permission operational note.
- **`#26` (YouTube adapter)** and **`#29` (X & YouTube metrics)**: Added Sec 9.1 certification notice and `selfDeclaredMadeForKids` user selection/notice, strict no-truncation validation (Sec III.C), conservative `5` uploads/day default cap, `DELETE /api/v1/accounts/{id}` OAuth token revocation + <=7-day Authorized Data purge (Sec III.D.2), and <=30-day auth/video reconfirmation check before retaining YouTube stats >30 days (Sec III.E.4).
- **`#28` (Metrics framework)** and **`#31` (LinkedIn metrics)**: Explicitly label derived metrics (`saves_per_1000`, per-1000 averages) as Ahem-computed (YouTube Sec III.E.2); note disconnect cleanup removes API-fetched metrics while preserving human-authored manual records.
- **`#35` (Release pipeline)**: Added release checklist item to verify all policy URLs in `docs/adr/0002-platform-terms.md` and re-read any page whose last-updated date changed since the previous check.

---

## Re-read schedule

- **Baseline read date**: `2026-12-17` (dates on each page recorded in the per-network tables above).
- **On every release (`#35`)**: Before tagging a release, check the official URLs listed in this ADR. Re-read any document whose `Last updated` / `Last revised` date changed (and re-check pages without a printed date at least quarterly, plus inspect LinkedIn Portal Analytics tab limits after app setup).
- **Operational cadence reminders**:
  - **Every <=30 days**: YouTube OAuth validity and video-existence check (`#26` / `#29`) to remain compliant with Sec III.E.4; Meta permission activity check (`<28 days` idle threshold under Sec 7.e.iii).
  - **Every <=60 days**: LinkedIn access token manual re-authorization (`#19`); Instagram long-lived token auto-refresh (`#23`).
  - **Every <=90 days**: Ensure YouTube API Project is not completely inactive (`>=90 days` curtailment rule, Sec III.D.4).
