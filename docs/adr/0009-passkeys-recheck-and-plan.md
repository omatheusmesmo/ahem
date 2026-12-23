# ADR 0009: Passkeys, second check of the spike and implementation plan

- Status: Accepted
- Date: 2026-12-23
- Decided by: the owner, on 2026-12-23: build passkeys in 0.1.0, native gate first
- Issue: [#116](https://github.com/omatheusmesmo/ahem/issues/116)
- Related: [ADR 0007: Passkeys as a second factor](0007-passkeys-webauthn.md), [ADR 0005: Multi-user isolation](0005-multi-user-isolation.md), [ADR 0008: Connecting accounts](0008-connecting-accounts.md)

## Context

[ADR 0007](0007-passkeys-webauthn.md) (accepted on 2026-12-22) already chose the Quarkus WebAuthn extension. This record does not reopen that choice. It was written one day later, against a `main` that had gained server side web sessions, more users and an OAuth server, to close part of what 0007 left unproven, to correct the parts that no longer match the code, and to size the work.

Evidence is marked **[ran]** (executed on 2026-12-23), **[code]** (read in the sources) or **[doc]** (read in documentation, page and date given).

## How web sign-in works today

All **[code]**, in `ahem-server`:

| Concern | Where |
|---------|-------|
| Form session mechanism, scheme `form` | `WebSessionAuthenticationMechanism`, `WebSessionIdentityProvider`, `WebSessionAuthenticationRequest` |
| `ahem-session`, `ahem-totp-challenge` and `ahem-totp-enrolment` cookies (AES-256-GCM) | `WebSessionCodec` |
| Server side session, revocation, step-up time and address | `WebSession`, `WebSessionService`, table `web_session` |
| Password step, then second factor step | `UiLoginResource`, `AppUserService.verifyPassword` and `verifySecondFactor` |
| TOTP enrolment, replacement, step-up pages | `UiSecurityResource`, `TotpCodec`, `TotpEnrolmentFilter`, `InvitationService` (invited users enrol before the account exists) |
| Recovery codes (10, Argon2id, single use) | `AppUserService`, `RecoveryCodeRepository` |
| Step-up | `StepUpGuard`: web through `web_session.step_up_at` (the cookie still has a field, but the identity is built from the row), REST through the `X-Ahem-Totp` header |
| Lockout and throttling | `AppUserService.recordFailure`, `FailureWindowLimiter`, `RateLimitFilter` |
| Sign-in behind an access proxy | `AppUserService.refusedByProxyBinding`, `ProxyAssertionFilter` |
| Audit | `AuditService`, table `audit_event` |

REST step-up failures are counted per API key or OAuth grant, not on the account. A step-up stops counting when the session's client address changes (`STEP_UP_VOIDED`).

## Options

| Option | Evidence for | Evidence against |
|--------|--------------|------------------|
| **A. Passkey as a second factor beside TOTP, with `quarkus-security-webauthn`** (recommended, as in 0007) | Programmatic `login` verifies and returns the record without signing anyone in **[code]** (`WebAuthnSecurity` lines 552 to 625; [guide](https://quarkus.io/guides/security-webauthn), read 2026-12-23: "The WebAuthnSecurity methods do not set or read the session cookie"). Version managed by the BOM. Adds no `quarkus-jackson` **[ran]** | Experimental (`status: "experimental"` in `quarkus-extension.yaml` **[code]**; same [guide](https://quarkus.io/guides/security-webauthn), read 2026-12-23). `register` and `login` take a Vert.x `RoutingContext` **[code]**, which needs the exception to `AGENTS.md` that 0007 grants. Unused routes and mechanism |
| **B. Own code on a small library** (`webauthn4j` directly, or an own verifier) | A registration and assertion round trip with `webauthn4j` alone works on the resolved Jackson **[ran]**, about 100 lines of scratch code | `webauthn4j` brings the same Jackson 3 artifacts, so it saves only the extension jar and its Vert.x types. Ahem would maintain options and native reflection. An own verifier is security protocol code with its own review |
| **C. No passkeys in 0.1.0** | No new dependency, no script in the UI, no open native risk | TOTP stays phishable in real time. #116 is in the 0.1.0 milestone, whose description is "every open issue" |

## Evidence gathered

### Dependencies

**[ran]** `dependency:tree` of `ahem-server` with and without a temporary, uncommitted `io.quarkus:quarkus-security-webauthn` dependency. Six jars are added:

| Artifact | Bytes |
|----------|------:|
| `webauthn4j-core` 0.31.11.RELEASE | 689808 |
| `webauthn4j-metadata` 0.31.11.RELEASE | 116992 |
| `jackson-dataformat-cbor` 3.1.9 | 74430 |
| `quarkus-security-webauthn` 4.0.2.1 | 72184 |
| `webauthn4j-core-async` 0.31.11.RELEASE | 63377 |
| `webauthn4j-metadata-async` 0.31.11.RELEASE | 25146 |
| Total | 1041937 |

`quarkus-jackson` and `quarkus-rest-jackson` are not in the tree. `webauthn4j-core` declares Jackson 3.2.3 and the BOM resolves 3.1.9.

### Behaviour on Jackson 3.1.9

0007 had only a link check. **[ran]** on the JVM (Java 25), with `webauthn4j-core-async` 0.31.11, the versions of the 4.0.2.1 BOM and the software authenticator of `webauthn4j-test`, using the same `verify*ResponseJSON` methods as the extension. ES256, attestation `none`, user verification required:

| Case | Result |
|------|--------|
| Registration | accepted |
| Assertion | accepted, counter 1 to 2 |
| Same assertion again, new counter kept | refused (`MaliciousCounterValueException`) |
| Same assertion again, counter not persisted | **accepted** |
| Other expected challenge | refused (`BadChallengeException`) |
| Other expected origin, or same host on another port | refused (`BadOriginException`) |
| Other relying party id | refused (`BadRpIdException`) |

The fourth row confirms why 0007 requires Ahem to persist the counter and to make the challenge single use. Synced passkeys that report zero get no help from the counter. The W3C Recommendation ([Web Authentication Level 3](https://www.w3.org/TR/webauthn-3/#sctn-cryptographic-challenges), §13.4.3, read 2026-12-23) says the Relying Party "SHOULD store the challenge temporarily until the operation is complete".

### Secure context and relying party id

- **[doc]** "WebAuthn API will not work on pages loaded over HTTP, unless it is localhost" ([Quarkus guide](https://quarkus.io/guides/security-webauthn), read 2026-12-23).
- **[doc]** A browser refuses a caller whose effective domain is an IP address: "Only the domain format of host is allowed here" ([W3C Level 3](https://www.w3.org/TR/webauthn-3/), ceremony algorithms of §5.1, read 2026-12-23). So `http://127.0.0.1:8080`, the address of the default bind, cannot use passkeys, while `http://localhost:8080` can.

## Corrections to ADR 0007

These are proposals. Accepting this record accepts them.

### 1. The passkey origin must be its own setting

0007 and the scope of #116 take `quarkus.webauthn.origins` from `ahem.public-base-url`. In the documented deployment that is not the address of the web UI: `docs/content/docs/self-hosting/public-access.md` publishes only `/oauth/callback/` and `/public/media/` under `AHEM_PUBLIC_BASE_URL` and keeps `/ui` private **[doc]** (read 2026-12-23). The owner reaches the UI through localhost or a private name, so every ceremony would fail on origin or relying party id (rows 6 and 7 above). #276 splits the public address in two, and neither half is defined as "where the browser opens the UI" in all deployments.

Proposal: `ahem.security.passkeys.origin` (`AHEM_SECURITY_PASSKEYS_ORIGIN`). Unset means passkeys are not offered. It accepts `https://<domain name>` or `http://localhost[:port]`, is validated at startup, and feeds `quarkus.webauthn.origins`. It is never taken from the request.

### 2. "Passkey only" blocks more than 0007 lists

A header cannot carry a ceremony, so REST step-up refuses. Actions behind REST step-up with no web page **[code]**: create an API key (`ApiKeyResource`), change the password (`MeResource`), user settings (`UserSettingsResource`), another user's limits and role ceiling (`UserAdminResource`), vault rotate and migrate (`VaultAdminResource`). 0007 names only API keys and vault. A password that cannot be changed without weakening the second factor is a poor state after an incident.

Proposal: the password change gets a web page before "passkey only" ships. The others get a page or are documented as needing the setting off.

Correction (#329): the password change already had a web form, on `/ui/settings` (#240), with a web step-up, and so did the user's own settings. Follow-up 6 is met by it.

### 3. Step-up and sign-in have moved

- A passkey step-up calls `WebSessionService.recordStepUp`, so it is bound to the client address like a code.
- A passkey sign-in step runs `refusedByProxyBinding`, the lockout check and the rate limits, as `verifySecondFactor` does.
- The OAuth consent page (CLI and other OAuth clients) and lifting a lockdown read the same step-up time, so they accept passkeys with no change of their own.

### 4. More users, same recovery rule

The CLI and `ahem-mcp` cannot run a ceremony: API keys are unaffected, and an OAuth consent happens in a browser where the passkey works. Recovery stays the single-use recovery codes. No endpoint may remove another user's passkeys or turn off their "passkey only" setting: that would be a second factor reset over HTTP, which `AGENTS.md` forbids for TOTP and [ADR 0005](0005-multi-user-isolation.md) does not offer. A user who loses the authenticator and all codes needs the operator and the database.

## Observation: the guide and the extension disagree on credential lists

- **[doc]** The sample answer under "Obtain a login challenge" in the [guide](https://quarkus.io/guides/security-webauthn) (read 2026-12-23) has a filled `allowCredentials`.
- **[code]** In 4.0.2.1, `WebAuthnSecurity.getLoginChallenge` puts that list behind `if (false)` (line 411), so it is always empty. The same holds for `excludeCredentials` (line 342). The comment points to [quarkus#44292](https://github.com/quarkusio/quarkus/issues/44292), still open on 2026-12-23.
- To reproduce (not run here): store a credential for a user, call `GET /q/webauthn/login-options-challenge?username=<user>`, and read `allowCredentials` in the answer.

This reads as a documentation defect, not a security one. Nothing was reported upstream.

## Recommendation

Build option A in 0.1.0 as 0007 decided, with the corrections above, and put the native gate first:

1. It is the only listed way to close real time phishing without owning protocol code.
2. What could be checked without a native build holds: the dependencies fit beside `jjq`, and the library works on the resolved Jackson.
3. The remaining large risk, the arm64 native executable, is cheap to test early. If it fails and the fallbacks of 0007 fail too, ship 0.1.0 without passkeys and keep the sentence in the self-hosting page that says so.

## Cost

About 1.0 MiB of jars. That is not the native cost: native executable size, image size, startup and resident memory are **not measured**. CI must compare the `footprint-report` of the first implementation pull request with `main`, against the budgets of `ci.yml` (image 320 MiB, startup 10000 ms, server RSS 256 MiB, stack RSS 1024 MiB), and the server must still fit its 512 MiB container limit. The registration and assertion paths must be reachable in that build, or the measurement leaves out the code that costs. That comparison was made on 2026-12-23 and every budget held: the numbers are in ADR 0007, "Measurement: native on arm64".

## Follow-up issues

Sizes are estimates of changed lines with tests: S up to 200, M up to 700, L more.

| # | Issue | Size |
|---|-------|------|
| 1 | Native gate: the extension, the smallest real registration and assertion, software authenticator test with its integration test, footprint numbers recorded in 0007 | M |
| 2 | Storage: migration for `passkey_credential` and `passkey_ceremony`, ports, adapter, ownership, counter, single use challenge, retention and user deletion | M |
| 3 | Setting `ahem.security.passkeys.origin`, startup validation, documentation, coordinated with #276 | S |
| 4 | Register, list and remove passkeys on `/ui/security`: script, content security policy group, denied extension routes in `e2e/anonymous-paths.tsv` | M |
| 5 | Sign-in and web step-up accept a passkey: session, proxy binding, lockout, rate limits, audit | M |
| 6 | Web page to change the password | S |
| 7 | "Passkey only", its recovery rules and the REST refusal (after 5 and 6) | M |

## Not verified

- Anything in a native executable, on arm64 or elsewhere.
- Anything running inside Quarkus: the extension was not booted, so its routes, mechanism next to `form`, cookies, `RoutingContext` injection on a virtual thread and user verification enforcement are only read in the code.
- Real browsers and authenticators, including whether they honour rebuilt option lists.
- RS256. Only ES256 was run.
- HTTPS certificates for tailnet names, and whether such a name behaves as expected in each browser.
- Behaviour behind Cloudflare Access.
- `quarkus-test-security-webauthn` against Ahem.
