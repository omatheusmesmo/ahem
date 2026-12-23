# ADR 0007: Passkeys (WebAuthn) as a second factor

- Status: Accepted
- Date: 2026-12-22
- Decided by: maintainer
- Issue: [#116](https://github.com/omatheusmesmo/ahem/issues/116)

## Context

The second factor is TOTP with recovery codes. A TOTP code can be relayed in real time by a fake sign-in page. A WebAuthn credential is bound to a relying party id and every response carries the origin the browser saw, so it cannot be relayed that way.

This record is based on reading the sources of `quarkus-security-webauthn` 4.0.2.1 and `webauthn4j` 0.31.11, the Quarkus 4.0.2.1 guide, the [W3C Web Authentication Level 3 Recommendation](https://www.w3.org/TR/webauthn-3/) and this repository, plus one `dependency:tree` and one static link check. Nothing was built into a native image or run. Statements marked **to verify** are for the implementation to prove.

## Decision

Use the Quarkus extension `quarkus-security-webauthn`:

- through its programmatic API (`WebAuthnSecurity.getRegisterChallenge`, `getLoginChallenge`, `register`, `login`), behind a port in `application.port`;
- with Ahem's own `ahem-session` cookie. `rememberUser` is never called and the extension's login cookie is never issued;
- with `/q/webauthn/register` and `/q/webauthn/login` left disabled, which is their default;
- with Ahem owning what the API contract leaves to the application: credential storage, ownership, counter persistence and single use of the challenge.

The guide and the Javadoc are explicit that with the programmatic API, `register` and `login` verify and return data, and storing, updating and signing in are the application's job. That is the contract Ahem implements.

## Options

| Option | For | Against |
|--------|-----|---------|
| **`quarkus-security-webauthn`, programmatic API** (chosen) | Maintained with the platform, version in the BOM, `webauthn4j` underneath, no protocol code to own, native reflection registered by the extension | Marked experimental. Needs the compensations below. Brings routes, a mechanism and a cookie Ahem does not use. Vert.x `RoutingContext` in one adapter |
| `webauthn4j` directly, behind the same port | Same verification library. Full control of options and challenge. No routes, mechanism, cookie or Vert.x | Ahem assembles parameters and options, and maintains the native reflection registrations |
| Own verifier, ES256 and RS256, attestation `none` | No new dependency, little reflection, every check visible here | Ahem owns security protocol code and its review |

The extension wins because the parts Ahem would have to write around it are application state (which the other two options need as well) and a small post-processing of the options. The other two add code that the platform already maintains.

**Revisit** if the native experiment below fails, if a platform upgrade removes or breaks the programmatic API or the option types, if the extension has a defect that the compensations cannot cover, or if it is deprecated. A fix upstream for [quarkus#44292](https://github.com/quarkusio/quarkus/issues/44292) only removes a compensation.

## What Ahem does itself

Line numbers refer to the 4.0.2.1 `WebAuthnSecurity`.

### Single use of the challenge

The challenge lives only in an encrypted cookie. The server keeps no record of it, so a kept cookie and assertion could be sent again. `getOrCreateChallenge` (line 441) also reuses the challenge of an existing cookie, so a new ceremony does not imply a new challenge. [§13.4.3](https://www.w3.org/TR/webauthn-3/#sctn-cryptographic-challenges) says the server should store the challenge until the operation completes.

Ahem adds a `passkey_ceremony` table: challenge hash (primary key), user, ceremony type, expiry, consumed time.

- A ceremony is started by a form `POST`, so a `GET` writes nothing. After `get*Challenge`, Ahem records the returned challenge. An existing row is accepted only for the same user and type while unused, and its expiry is extended. Otherwise Ahem removes the challenge cookie and asks the user to start again.
- On the answer, before `register` or `login`, Ahem reads the challenge from `clientDataJSON` and consumes the row with one conditional update (same user, same type, unused, unexpired). Zero rows is a refusal. A replay, a concurrent second use and a challenge Ahem never issued all fail here. The library still checks that the same value matches the cookie.
- Rows expire no earlier than the cookie and are removed by a retention rule.

### Ownership

`login` finds the credential by the id the client sent and allows exactly that id (lines 568 to 608). It does not know who passed the password. After `login`, Ahem requires the returned record's credential id to belong to the user of the pending sign-in or of the session, and a `userHandle`, when present, to equal that user's handle ([§7.2](https://www.w3.org/TR/webauthn-3/#sctn-verifying-assertion)). Nothing is updated or granted before this check.

### Signature counter

`webauthn4j` already refuses the case that matters: when the presented or the stored counter is not zero and the presented one is not greater, its default handler throws (`MaliciousCounterValueException`), and on success it sets the new value on the record. The extension does not persist it. Ahem returns the stored counter from `WebAuthnUserProvider.findByCredentialId` and, after the ownership check, saves `record.getCounter()` with a conditional update, so two concurrent assertions cannot both move it. Synced passkeys report zero and are accepted.

### Credential lists and user handle

The extension sends empty `excludeCredentials` and `allowCredentials` (`if (false)`, lines 342 and 411) and a random `user.id` per registration (line 357). The disabled lists are deliberate, to avoid account enumeration by anonymous callers ([quarkus#44292](https://github.com/quarkusio/quarkus/issues/44292)). Ahem only builds options after the password step, so that concern does not apply.

`get*Challenge` returns the `webauthn4j` options object before it is serialised, and its constructors and getters are public. Ahem builds a copy with the stored credential descriptors and `user.id` set to the 16 bytes of `app_user.id` (random, no personal data, [§14.6.1](https://www.w3.org/TR/webauthn-3/#sctn-user-handle-privacy)), and serialises it with `toJsonString`. `register` and `login` do not depend on these members. A unique constraint on the credential id refuses a duplicate registration ([§7.1](https://www.w3.org/TR/webauthn-3/#sctn-registering-a-new-credential)). **To verify:** that browsers and authenticators honour the rebuilt options.

### Routes, mechanism and cookies

Enabling the extension always registers `GET /q/webauthn/register-options-challenge`, `login-options-challenge`, `webauthn.js`, `logout` and `GET /.well-known/webauthn`. They cannot be disabled one by one (`quarkus.webauthn.enabled` turns off the whole extension). In `application.properties` none of them is public, so the final `deny` rule covers them. This rule is now load bearing: they must stay unreachable, and they are added to `e2e/anonymous-paths.tsv`. The `%dev` rule that opens `/q/*` opens them in dev mode only.

The extension's authentication mechanism and its identity provider are also always registered. Ahem never issues its login cookie, and that mechanism must never grant access:

- every permission with policy `authenticated` or `deny` keeps pinning `api-key` or `form`, and new ones must do the same;
- `getRoles` returns an empty set;
- no code treats an identity on a public path as a signed-in Ahem user;
- a test presents the extension's cookies on each protected surface and expects a refusal.

Without `quarkus.http.auth.session.encryption-key` the extension logs the temporary key it generates, at `WARN`. Ahem raises that logger (`io.quarkus.security.webauthn.WebAuthnRecorder`) to `ERROR`. With a configured key, the extension shares it, but Ahem's cookies bind their purpose as authenticated data, so neither side accepts the other's cookies.

The challenge cookie is not `HttpOnly`, and it is `Secure` only when the request scheme resolves to https. Ahem cannot configure either. The value is encrypted and, with the record above, usable once. This residual is accepted.

### Configuration

| Property | Value | Why |
|----------|-------|-----|
| `quarkus.webauthn.origins` | from `ahem.public-base-url` | Unset, the extension takes the origin from the request, which behind a tunnel is not what the browser signs. Scheme, host and port are compared, a path is ignored |
| `quarkus.webauthn.relying-party.id` | unset | Defaults to the host of the origin |
| `quarkus.webauthn.relying-party.name` | `Ahem` | |
| `quarkus.webauthn.session-timeout` | `PT5M` | Lifetime of the challenge cookie (default 30 minutes) |

The defaults already require user presence and user verification, ask for attestation `none` and offer ES256 and RS256. `webauthn4j` refuses `crossOrigin` and `topOrigin` client data, since no top origin is configured.

### Content security policy and script

`/ui/*` is served with `script-src 'none'`. The pages that run a ceremony (the second factor step of sign-in, step-up, and passkey management) get their own filter group with `script-src 'self'`, and are excluded from the `ui-security` pattern so that every path still matches one group. Ahem ships its own small script under `/ui/assets/`, with no build step ([ADR 0003](0003-web-ui-qute.md)). The extension's `webauthn.js` stays denied.

### Vert.x

`AGENTS.md` forbids direct Vert.x use unless an issue allows it. The implementation issue allows exactly this: one outbound adapter (`adapter.out.webauthn`) injects the request's `RoutingContext`, passes it to `WebAuthnSecurity` and uses it to remove the challenge cookie. The port carries only Ahem records, and `domain` and `application` see no Vert.x or extension type. The adapter fills `WebAuthnRegisterResponse` and `WebAuthnLoginResponse`, so it needs no Vert.x `JsonObject`. **To verify:** that the injected `RoutingContext` is available in a Quarkus REST request on a virtual thread.

The same adapter implements `WebAuthnUserProvider`, on virtual threads, as a read-only view of the stored credentials. Ahem writes them itself.

## Jackson

The extension adds `webauthn4j` 0.31.11, which uses Jackson 3 (`jackson-databind` 3.1.9 as resolved by the BOM, already present through `quarkus-smallrye-openapi`, and `jackson-dataformat-cbor`, which is new). It does not add `quarkus-jackson`, so it does not conflict with `jjq-quarkus`, which rejects that capability and not the jars. All `tools.jackson` references of the `webauthn4j` jars link against 3.1.9. That is a link check, not a behaviour test. Ahem code still imports no Jackson type.

`quarkus-test-security-webauthn` brings a Jackson 2 CBOR artifact in test scope and its authenticator assumes `localhost`. The implementation uses it if it fits and writes a software authenticator otherwise.

## Behaviour

### Relying party id and hostname

Passkeys are offered only when `ahem.public-base-url` is `https` with a domain name, or `http://localhost`. An IP address is not a valid relying party id. A browser that reaches Ahem through another name cannot use them.

**Changing the hostname makes every passkey unusable.** Each credential keeps its relying party id, so the Security page can name the stale ones. Related origin requests ([§5.11](https://www.w3.org/TR/webauthn-3/#sctn-related-origins)) are not supported, and a parent domain is not offered as the id because sibling hosts would share the credential scope.

### "Passkey only" and recovery

- A passkey can be registered only when TOTP is enrolled, after a fresh step-up. Recovery codes therefore always exist. TOTP stays stored.
- With "passkey only" on, sign-in and web step-up accept a passkey or a recovery code. A TOTP code is refused.
- REST step-up refuses with a problem response, because a header cannot carry a ceremony. Account disconnect and bulk approval remain available in the web UI. Creating `approver` or `admin` API keys and vault rotation or migration have no web page: the owner turns "passkey only" off, runs the action and turns it on again.
- Removing the last usable passkey while "passkey only" is on is refused.
- Recovery is a recovery code. One code signs in and counts as a fresh step-up, enough to register a new passkey or turn the setting off. The setting is never turned off automatically.
- With all 10 codes used and no usable passkey there is no way in over HTTP. The operator clears the flag in the database. The documentation must say so.
- Recovery codes and the password can still be phished, and a stolen session cookie is not affected by any of this. The UI says so, and says that without "passkey only" the TOTP path stays open.

### Other rules

- No new anonymous route. The script submits an ordinary form to the existing sign-in and step-up paths, so CSRF, the origin guard, rate limits, lockout and path policy apply.
- Registration, removal and the "passkey only" switch increment `session_version` and reissue the current cookie.
- `lastTotpVerifiedAt` becomes the time of the last second factor. The cookie format does not change.
- Stored per credential: credential id, public key, algorithm, counter, AAGUID (all required by the extension to rebuild the record), transports, relying party id, label, created and last used times.
- At most 10 passkeys per user.
- Audit `PASSKEY_REGISTERED`, `PASSKEY_REMOVED`, `PASSKEY_ONLY_ENABLED`, `PASSKEY_ONLY_DISABLED` (added to the alert defaults). Sign-in and step-up use the existing actions with target `passkey`.

## Measurement: native on arm64

Measured on 2026-12-23 by the `native` job of `ci.yml` (`ubuntu-24.04-arm`, Mandrel for JDK 25) on the branch of #324, which added `quarkus-security-webauthn` and one registration and one assertion reached from a route, with a software authenticator test and its `@QuarkusIntegrationTest` subclass. The integration test passed against the native executable. The baseline is the latest green run of `main` at that time (`c4a831c1`), which the branch contained.

| Measure (`ahem-server`) | `main` (`c4a831c1`) | With the extension (`3b548779`) | Difference | Budget |
| --- | --- | --- | --- | --- |
| Native executable | 171.3 MiB | 175.1 MiB | +3.8 MiB | none |
| Container image | 192.2 MiB | 196.0 MiB | +3.8 MiB | 320 MiB |
| Process start to first ready answer | 645 ms | 659 ms | +14 ms | 10000 ms |
| Resident memory after startup (server) | 213.9 MiB | 217.0 MiB | +3.1 MiB | 256 MiB |
| Total stack resident memory (server and PostgreSQL) | 268.3 MiB | 271.4 MiB | +3.1 MiB | 1024 MiB |
| Peak during a 300 MiB streaming upload (server) | 221.2 MiB | 225.7 MiB | +4.5 MiB | none |

Every budget holds, so the extension stays and neither fallback (`webauthn4j` directly behind the same port, an own verifier) is needed.

Limits of this measurement:

- One run on each side, so the startup and memory differences are not shown to be outside the variation between runs. The executable and image sizes do not vary between runs.
- The report gives no native code area and no image heap for the server (`n/a`), so those two are not compared.
- The branch exercised one registration and one assertion. The complete feature adds storage, pages and a script, which this does not measure.
- A hosted arm64 runner, not the Orange Pi 5.

## Consequences

- Follow-up issues carry the implementation (the plan is in ADR 0009). #116 stays open until they land.
- The web UI gets its first script, and `script-src 'none'` no longer holds on the ceremony pages.
- One migration: `passkey_credential`, `passkey_ceremony` and `app_user.passkey_only`.
- A platform upgrade must run the passkey tests with care while the extension is experimental.
- Passkeys depend on a stable public hostname. The self-hosting documentation must say it before the first registration.

## Not established

- Native size and memory of the complete feature, and behaviour on the Orange Pi 5 itself. The gate above measured the extension with one ceremony on a hosted arm64 runner.
- Behaviour of `webauthn4j` on Jackson 3.1.9 beyond linking.
- Which browsers in use support `parseCreationOptionsFromJSON` and `toJSON`. The script may need a short base64url fallback.
- Behaviour with real authenticators.
