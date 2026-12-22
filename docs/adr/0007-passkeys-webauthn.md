# ADR 0007: Passkeys (WebAuthn) as a second factor

- Status: Proposed
- Date: 2026-12-21
- Decided by: pending maintainer review
- Issue: [#116](https://github.com/omatheusmesmo/ahem/issues/116)

## Context

The second factor is TOTP with recovery codes. A TOTP code can be relayed in real time by a fake sign-in page. A WebAuthn credential is bound to a relying party id and every response carries the origin the browser saw, so it cannot be relayed that way.

This record answers the four questions of the spike. It is based on reading POMs, the extension sources, the Quarkus 4.0.2.1 guide, the [W3C Web Authentication Level 3 Recommendation](https://www.w3.org/TR/webauthn-3/) (25 August 2026) and this repository, plus one `dependency:tree` and one static link check. Nothing was built into a native image or run.

### How the second factor works today

| Concern | Where |
|---------|-------|
| Sign-in | `UiLoginResource`: password at `POST /ui/j_security_check`, then a sealed `ahem-totp-challenge` cookie (5 minutes), then `POST /ui/login/totp` calls `AppUserService.verifySecondFactor` (TOTP or recovery code) |
| Session | `WebSessionCodec` seals `ahem-session` (AES-256-GCM). `WebSessionAuthenticationMechanism` and `WebSessionIdentityProvider` check timeouts and `app_user.session_version` |
| Step-up, web | `StepUpGuard` reads `lastTotpVerifiedAt` from the cookie, `POST /ui/security/step-up` refreshes it (TOTP or recovery code) |
| Step-up, REST | `X-Ahem-Totp`, `StepUpGuard.requireRestStepUp`, `AppUserService.verifyRestStepUpCode` (TOTP only) |
| Storage | `app_user.totp_*` (secret sealed through `KeyProvider`), `recovery_code` (Argon2id) |
| Abuse limits | Account lockout on second-factor failures, `ui-login` rate limit on both sign-in posts, per-credential throttle for REST |
| Audit | `AuditService`, actions such as `LOGIN_SUCCESS`, `LOGIN_TOTP_FAILED`, `STEP_UP_VERIFIED` with a `target` naming the factor |
| Public URL | `ahem.public-base-url`, read through `OAuthConfig.publicBaseUrl()` (default `http://localhost:8080`) |

A passkey plugs in as an alternative factor at the two places that already take a code: `POST /ui/login/totp` and `POST /ui/security/step-up`.

One constraint shapes every option. WebAuthn is only reachable from JavaScript, and `/ui/*` is served with `script-src 'none'` (`quarkus.http.filter.ui-security` in `application.properties`). Any passkey support needs a first-party script and a relaxed `script-src 'self'` on the pages that run a ceremony.

## Question 1: is the extension in the BOM, and what is its storage contract?

Yes. `io.quarkus.platform:quarkus-bom:4.0.2.1` manages `io.quarkus:quarkus-security-webauthn` and `io.quarkus:quarkus-test-security-webauthn` at 4.0.2.1. Its own metadata and [guide](https://quarkus.io/guides/security-webauthn) mark it **experimental**.

**Contract.** The application implements one bean, `WebAuthnUserProvider`, with Mutiny return types: `findByUsername`, `findByCredentialId`, `store`, `update(credentialId, counter)` and `getRoles`. `WebAuthnCredentialRecord.RequiredPersistedData` is what to persist: username, credential id, AAGUID, public key, public key algorithm and counter. Transports and a display name are not part of it.

**Endpoints and cookies.** `/q/webauthn/register` and `/q/webauthn/login` exist only when enabled (both default to off). With the extension enabled, the options routes, `webauthn.js`, `logout` and `/.well-known/webauthn` are always registered; the current path policy denies them, which is what we want. A `WebAuthnAuthenticationMechanism` bean is always created with its own `quarkus-credential` cookie, but it only authenticates a request that carries that cookie.

**Fit with `ahem-session`.** It fits through the programmatic API: `WebAuthnSecurity.getRegisterChallenge`, `getLoginChallenge`, `register` and `login` verify and return data without signing anyone in (`rememberUser` is a separate call). Ahem would keep its own mechanism and cookie.

What the 4.0.2.1 sources show the application would still have to do:

- **Single-use challenge.** The challenge lives only in an encrypted cookie with an expiry (`PersistentLoginManager`, the 30 minute `session-timeout`). `removeCookie` asks the browser to drop it, nothing on the server remembers it. A client that kept the cookie and the assertion can send both again; only the signature counter would stop it, and it is often zero. The issue requires a replayed assertion to fail.
- **Ownership.** `login` looks the credential up by id and never compares it with the user who passed the password.
- **Counter.** `login` does not call `update`.
- **Options.** `excludeCredentials` and `allowCredentials` are hard coded to empty (`if (false)`), and each registration gets a random user handle.
- **Configuration.** It reads `quarkus.webauthn.origins` and `quarkus.webauthn.relying-party.id`, not `ahem.public-base-url`. Unset, both come from the request URI.
- **Vert.x.** The methods take a `RoutingContext`, so `AGENTS.md` would need an exception to "no direct Vert.x APIs".
- **Log.** Without `quarkus.http.auth.session.encryption-key`, the recorder logs the random key it generates.

## Question 2: does it bring Jackson?

Runtime dependencies added by the extension (from `dependency:tree` with only this extension, `quarkus-core`, security, ArC and `quarkus-vertx-http` omitted):

```
com.webauthn4j:webauthn4j-core-async:0.31.11.RELEASE
  com.webauthn4j:webauthn4j-core:0.31.11.RELEASE
    tools.jackson.core:jackson-databind:3.1.9
      com.fasterxml.jackson.core:jackson-annotations:2.21
    tools.jackson.dataformat:jackson-dataformat-cbor:3.1.9
com.webauthn4j:webauthn4j-metadata-async:0.31.11.RELEASE
  com.webauthn4j:webauthn4j-metadata:0.31.11.RELEASE
jakarta.ws.rs:jakarta.ws.rs-api:4.0.0
```

| Artifact | Arrives | Already on the `ahem-server` classpath |
|----------|---------|----------------------------------------|
| `tools.jackson.core:jackson-core` | through `quarkus-vertx` | yes (`quarkus-vertx`, `smallrye-open-api-core`) |
| `tools.jackson.core:jackson-databind` | through `webauthn4j-core` | yes (`smallrye-open-api-core`) |
| `jackson-dataformat-cbor` (Jackson 3) | through `webauthn4j-core` | no, new |
| `quarkus-jackson` | does not arrive | no |
| A Jackson codec in `vertx-web` | does not arrive | no |

**This does not collide with `jjq-quarkus`.** The conflict is with the extension, not the jars: `JjqProcessor.rejectJacksonExtension` in `jjq-quarkus-deployment:0.3.0` fails the build when the capability `io.quarkus.jackson` is present, and only `quarkus-jackson` provides it. `quarkus-mcp-server` hits exactly that ([quarkus-mcp-server#1210](https://github.com/quarkiverse/quarkus-mcp-server/issues/1210)); `quarkus-smallrye-openapi` brings the libraries only and is accepted. The deployment POM of the WebAuthn extension declares no Jackson module either. `jjq-quarkus` registers its own Vert.x `JsonFactory`, and Jackson databind is already present, so the codec choice does not change.

`webauthn4j` 0.31.11 is compiled against Jackson 3.2.3 and the BOM resolves 3.1.9. All 622 `tools.jackson` method and field references of its four jars resolve against 3.1.9. That is a link check, not a behaviour test.

## Question 3: native on arm64, size and memory

**Not measured.** The evidence available without a native build:

- Upstream has `NativeWebAuthnResourceIT`, which runs the full registration and login ceremonies (ES256, attestation `none`) against a native binary. Its CI runs `security-webauthn` on x86 with the reactive stack, so it says nothing about Mandrel on arm64 or about Ahem.
- The deployment step registers reflection for the `webauthn4j` type hierarchies and initialises `FidoMDS3MetadataBLOBAsyncProvider` at run time. The reflection has a cost in image size that only a build can show.
- ES256 needs `KeyFactory` `EC` and `Signature` `SHA256withECDSA`, RS256 the `RSA` equivalents. Both come from JDK providers. Ahem sets no `quarkus.security.security-providers` and does not register BouncyCastle as a JCA provider (it uses the Argon2 classes directly). The native binary already opens TLS connections to the networks, so elliptic curve support is very likely included, but that is an inference.
- Cached jar sizes: about 0.9 MB of `webauthn4j` and 75 KB of CBOR. Jar size does not predict native size.

**Experiment for the implementation branch** (either option):

1. Add the registration and assertion code with a software authenticator test and its `@QuarkusIntegrationTest` subclass, reached from a real route so it is not removed as dead code.
2. Open the pull request. The `native` job of `ci.yml` (`ubuntu-24.04-arm`) runs `./mvnw -B verify -Dnative -Dquarkus.native.enable-reports=true -Dahem.skipUnitTests=true`, then `scripts/footprint.sh`.
3. Compare the `footprint-report` artifact with the one from the latest `main` run: native executable size, container image size, process start to first ready answer, resident memory after startup, total stack memory, native code area and image heap. `native-build-reports` explains any difference.
4. It passes when the integration test is green and the job budgets hold: `AHEM_BUDGET_IMAGE_MIB=320`, `AHEM_BUDGET_STARTUP_MS=10000`, `AHEM_BUDGET_RSS_MIB=256`, `AHEM_BUDGET_STACK_RSS_MIB=1024`.
5. Write the two columns and the differences into this record.

## Question 4: a minimal verifier without the extension

Smaller than expected, because CBOR can be avoided. [§5.2.1.1](https://www.w3.org/TR/webauthn-3/#sctn-public-key-easy) lets a relying party that does not check attestation take the authenticator data from `getAuthenticatorData()` and the public key, as SubjectPublicKeyInfo, from `getPublicKey()`. Java reads that with `X509EncodedKeySpec`. The COSE key is never parsed. Nothing is lost: with attestation `none` no signature covers the key in either form.

If a later change needs the COSE key, a reader for the fixed ES256 map (five integer keys, two 32 byte strings) is about 60 lines. Parsing `attestationObject` in general is not worth writing by hand.

### Registration ([§7.1](https://www.w3.org/TR/webauthn-3/#sctn-registering-a-new-credential))

1. Parse `clientDataJSON` into a jjq record (unknown members ignored, [§5.8.1.1](https://www.w3.org/TR/webauthn-3/#clientdatajson-serialization)): `type` is `webauthn.create`, `challenge` is the one issued, `origin` is the expected one, `crossOrigin` is not true, `topOrigin` is absent.
2. Read the authenticator data ([§6.1](https://www.w3.org/TR/webauthn-3/#sctn-authenticator-data)): `rpIdHash` (32 bytes) is SHA-256 of the relying party id, flags (1 byte) have UP, UV and AT set, BS is not set without BE, `signCount` (4 bytes).
3. Read the attested credential data ([§6.5.1](https://www.w3.org/TR/webauthn-3/#sctn-attested-credential-data)): AAGUID (16 bytes), id length (2 bytes), credential id, at most 1023 bytes, equal to `rawId`.
4. The algorithm is one we asked for, the key decodes, and for ES256 it is on P-256.
5. The credential id is not registered yet.

### Assertion ([§7.2](https://www.w3.org/TR/webauthn-3/#sctn-verifying-assertion))

1. The credential id is in the list sent as `allowCredentials` and belongs to the user of the pending sign-in or session. A returned `userHandle`, if any, matches.
2. `clientDataJSON` as above with `type` `webauthn.get`.
3. `rpIdHash`, UP and UV as above. BE equals the stored value.
4. `Signature.getInstance("SHA256withECDSA")` over `authenticatorData || SHA-256(clientDataJSON)`. WebAuthn sends the ES256 signature as an ASN.1 DER `Ecdsa-Sig-Value` ([§6.5.5](https://www.w3.org/TR/webauthn-3/#sctn-signature-attestation-types)), which is what this algorithm takes, so no conversion is needed.
5. If the presented or the stored `signCount` is not zero, the presented one is greater ([§6.1.1](https://www.w3.org/TR/webauthn-3/#sctn-sign-counter)). Refuse otherwise. Synced passkeys report zero.
6. Store the new counter and backup state.

### What carries the phishing resistance

The exact origin ([§13.4.9](https://www.w3.org/TR/webauthn-3/#sctn-validating-origin)), `rpIdHash`, a fresh single-use challenge ([§13.4.3](https://www.w3.org/TR/webauthn-3/#sctn-cryptographic-challenges)) and the signature over both. UP and UV prove a person and a PIN or biometric. The counter only helps to detect a cloned authenticator.

### Stored per credential

Credential id, public key (SubjectPublicKeyInfo), algorithm, signature counter, transports, backup eligible and backup state, relying party id, a label, created and last used times. The user handle is the 16 bytes of `app_user.id`, which is random and holds no personal data ([§14.6.1](https://www.w3.org/TR/webauthn-3/#sctn-user-handle-privacy)).

### Estimate

| Part | Classes | Lines |
|------|---------|-------|
| Verifier: client data record, authenticator data reader, relying party, verification | 4 | 250 to 350 |
| RS256 next to ES256 | 0 | about 15 |
| Software authenticator for tests (JCA and jjq, no CBOR) | 1 | about 120 |
| Verifier tests | 1 | 200 to 300 |

The rest of the feature (table, repository, service, templates, script, configuration of headers) is the same size under both options.

ES256 alone follows the issue. Level 3 advises EdDSA, ES256 and RS256 for wide support, so the implementation should add RS256: it costs one more signature name.

## Relying party id, origin and hostname changes

Both values come from `ahem.public-base-url` and never from the request. Behind a tunnel or reverse proxy the container sees an internal host and scheme, but the browser signs the public origin.

- Relying party id: the host, lower case.
- Expected origin: scheme, host and port (default port omitted), without path. Exact match.
- Passkeys are offered only when the URL is `https` with a domain name, or `http://localhost`. An IP address is not a valid relying party id.
- A browser that reaches Ahem through another name (a LAN address) cannot use the passkeys.
- **Changing the hostname makes every passkey unusable.** Each credential keeps its relying party id, so the Security page can name the stale ones. Related origin requests ([§5.11](https://www.w3.org/TR/webauthn-3/#sctn-related-origins)) need the old domain to stay under the owner's control and are not worth supporting here. Using a parent domain as the id would survive a subdomain change but share the credential scope with sibling hosts, so it is not offered.

## "Passkey only" and recovery

- A passkey can be registered only when TOTP is enrolled, after a fresh step-up. Recovery codes therefore always exist, and the checks that depend on `totpEnabled` stay valid. TOTP stays stored.
- With "passkey only" on, sign-in and web step-up accept a passkey or a recovery code. A TOTP code is refused.
- REST step-up refuses with a problem response, because a header cannot carry a WebAuthn ceremony. Account disconnect and bulk approval remain available in the web UI. Creating `approver` or `admin` API keys and vault rotation or migration have no web page: the owner turns "passkey only" off, runs the action and turns it on again.
- Removing the last usable passkey while "passkey only" is on is refused.
- **Recovery** is a recovery code, as the issue says. One code signs in and counts as a fresh step-up for `ahem.security.step-up.max-age`, enough to register a new passkey or turn the setting off. This also covers a hostname change. The setting is never turned off automatically.
- With all 10 codes used and no usable passkey there is no way in over HTTP. The operator clears the flag in the database. The documentation must say so.
- Recovery codes and the password can still be phished, and a stolen session cookie is not affected by any of this. The UI says so, and says that without "passkey only" the TOTP path stays open.

## Design rules for either option

- No new anonymous route. The page renders the ceremony options, the script calls the browser API and submits an ordinary form to `/ui/login/totp` or `/ui/security/step-up`, so CSRF, the origin guard, rate limit, lockout and path policy apply unchanged. Registration and removal live under `/ui/security`.
- `script-src 'self'` only on the pages that need it, with one filter group per path. The script stays under `/ui/assets/`, with no build step ([ADR 0003](0003-web-ui-qute.md)).
- Ask for user verification (`required`), `allowCredentials` and `excludeCredentials` from the stored list, attestation `none`, challenge of 32 random bytes.
- The challenge sits in a sealed cookie bound to user, ceremony type, expiry and a per-user ceremony number. Verification advances that number with one conditional update, so a replay or a concurrent second use fails and a `GET` writes nothing.
- Registration, removal and the "passkey only" switch increment `session_version` and reissue the current cookie, as enrolment does.
- `lastTotpVerifiedAt` becomes the time of the last second factor. The cookie format does not change.
- Audit `PASSKEY_REGISTERED`, `PASSKEY_REMOVED`, `PASSKEY_ONLY_ENABLED`, `PASSKEY_ONLY_DISABLED` (added to the alert defaults); sign-in and step-up use the existing actions with target `passkey`.
- Cap the number of passkeys per user at 10.

## Options

| Option | For | Against |
|--------|-----|---------|
| `quarkus-security-webauthn`, programmatic API | Maintained, widely used parsing and verification (`webauthn4j`), more algorithms and attestation if ever needed, preferred by the `AGENTS.md` extension rule | Experimental. Challenge replay, ownership, counter, options and origin configuration remain ours. Unused routes, mechanism and cookie. Vert.x exception. One new library family, reflection registrations of unmeasured cost. Upstream test helper needs a Jackson 2 test artifact and assumes `localhost` |
| Own verifier, ES256 and RS256, attestation `none` | No new dependency. No CBOR, no new Jackson, no new reflection beyond one record. All cryptography is JCA. Every check is visible and tested here | We own security protocol code. No attestation. Needs careful review |
| Defer | No work, no script in the UI | The TOTP relay path stays open |

## Decision

**Proposed: write the own verifier**, behind a port in `application.port` so that the library can replace it without touching the use cases or the storage.

The extension does fit: Jackson does not block it. It is not chosen because, for one owner account with attestation `none`, the part it would save is a few hundred lines of parsing and one signature call, while the parts that are easy to get wrong stay in Ahem either way.

Use the extension instead if any of these hold: attestation is required, more than ES256 and RS256 are required, or the maintainer does not want to own verification code.

**Cost.** About 250 to 350 lines of verifier plus tests, on top of a feature of roughly 700 lines (table, service, pages, script) that either option needs. These are estimates, not measurements. A security review of the verifier is part of the work.

## Consequences

- A follow-up issue carries the implementation. #116 stays open until the native measurements are in this record.
- The web UI gets its first script, and `script-src 'none'` no longer holds on the ceremony pages.
- One migration (a `passkey_credential` table and two `app_user` columns), with the next free Flyway version at that time.
- Passkeys depend on a stable public hostname. The self-hosting documentation must say it before the first registration.

## Not established

- Native size, memory and behaviour on arm64.
- Behaviour of `webauthn4j` on Jackson 3.1.9 beyond linking.
- Which browsers in use support `parseCreationOptionsFromJSON` and `toJSON` ([§5.1.8](https://www.w3.org/TR/webauthn-3/#sctn-parseCreationOptionsFromJSON)). The script may need a short base64url fallback.
- Behaviour with real authenticators. All tests planned here use a software one.
