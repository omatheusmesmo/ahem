# AGENTS.md

Canonical instructions for humans and coding agents working on Ahem. `CLAUDE.md` only imports this file.

Ahem is a self-hosted social publishing service: a REST API, an MCP server, a web UI and a CLI over one core. It ships as a GraalVM (Mandrel) native executable in a small container. The reference deployment is an Orange Pi 5 (RK3588S, `linux/arm64`, 8 GB RAM) that also runs other services. Starting budget: 512 MB container limit for the server and 512 MB for PostgreSQL.

## Stack

- Java 25, Maven wrapper (`./mvnw`), Quarkus 4.0 through `io.quarkus.platform:quarkus-bom` and `quarkus-mcp-server-bom` (version property `quarkus.platform.version` in the parent POM).
- Never pin a version the platform BOM already manages. The only exceptions are build tools the BOM does not manage (`quarkus-ide-config`, plugin versions) and plugin dependencies, which cannot see `dependencyManagement` (`javaparser-core` for `impsort`, kept equal to the BOM version).
- Modules: `ahem-api` (shared records, no Quarkus runtime dependency, indexed with `jandex-maven-plugin`), `ahem-kit` (pure Java, no Quarkus), `ahem-password` (pure Java Argon2id PHC core and password policy shared by `ahem-server` and `ahem-cli`, no Quarkus, indexed with `jandex-maven-plugin`), `ahem-vault-spi` (pure Java `KeyProvider` port and exceptions, indexed with `jandex-maven-plugin`), `ahem-vault-transit` (optional HashiCorp Vault / OpenBao Transit key provider included only with `-Pvault-transit`, zero Jackson), `ahem-server` (the Quarkus application, `jjq`-based), `ahem-cli` (Quarkus command mode, `jjq`-based), `ahem-mcp` (standalone Quarkus MCP server using `quarkus-mcp-server-http` + Jackson until `quarkiverse/quarkus-mcp-server#1210` allows coexisting with `jjq-quarkus`).
- Base package `dev.omatheusmesmo.ahem`, groupId `dev.omatheusmesmo`.

## Commands

- Build and test everything: `./mvnw -B verify`. Use JDK 25.
- Run the server in dev mode: `./mvnw quarkus:dev -pl ahem-server -am` (`-am` is required: `ahem-api` is resolved from the reactor, not from a local repository).
- Build the native executables and run the integration tests against them: `./mvnw -B verify -Dnative`. The build runs in the Mandrel builder image (`quarkus.native.container-build=true`), so it needs Docker or Podman and no local GraalVM. On a machine with little free memory add `-Dquarkus.native.native-image-xmx=6g`.
- Skip the JVM unit tests and keep the integration tests with `-Dahem.skipUnitTests=true` (Surefire only: the test classes still compile and Failsafe still runs). The native CI job uses it because the `verify` job already runs the unit tests. Do not use `-DskipTests` for this, because it also skips Failsafe: `ahem.skipUnitTests` defaults to `${skipTests}`, so `-DskipTests` still skips every test, which the image and release builds rely on. Never give Surefire a `skipTests` value that ignores `skipTests`.
- Build the server image from source: `docker build -t ahem:dev .`. Run the stack: `docker compose -f deploy/compose.yaml up -d` with `deploy/.env` copied from `deploy/.env.example`.
- Compose network layout: `postgres` joins only the `internal` network `backend`; `ahem` joins `backend` and `default`, the only network with a way out, whose subnet (`AHEM_EGRESS_SUBNET`) the documented firewall rules name. A new service in a compose file joins `backend` only when it must reach PostgreSQL, keeps `no-new-privileges` and a `pids_limit`, and never mounts an engine socket. A new outbound destination of the server is added to the table in `docs/content/docs/self-hosting/network-isolation.md`. `scripts/check-compose-overlay.sh` checks the base file and the overlay.
- Run the stack behind a Cloudflare Tunnel with no host port: `docker compose -f deploy/compose.yaml -f deploy/compose.cloudflared.yaml up -d`. It needs `deploy/cloudflared/config.yml` and the tunnel credentials file, both git-ignored. Check the overlay without starting anything: `scripts/check-compose-overlay.sh` (runs in the `containers` job of `security.yml`). `scripts/check-edge-isolation.sh` starts PostgreSQL and Ahem through the overlay without the connector and checks that the host cannot reach them and that PostgreSQL has no way out (runs in the `overlay-isolation` job; it needs Docker and `AHEM_IMAGE` and `ALPINE_IMAGE` set, as the workflow does).
- Measure the native footprint (locally after a native build, in CI with budget thresholds, or standalone on an Orange Pi 5 against a published image): `scripts/footprint.sh` (`.github/scripts/footprint.sh` delegates to it). `AHEM_BUDGET_STARTUP_MS` checks process start (`.State.StartedAt`) to the first ready answer, so it leaves out container creation; every report row label says what it includes.
- Run the native end-to-end suite against a native server container built with `-Dahem.test.clock-control.enabled=true`, native CLI/MCP binaries, PostgreSQL 18, and WireMock: `scripts/e2e-native.sh`. The build-time property `ahem.test.clock-control.enabled` defaults to `false` so `/api/v1/test/clock/*` is compiled out of production builds.
- Run the ZAP baseline scans and the anonymous path check against the native end-to-end stack: `ZAP_IMAGE=<pinned image from zap-nightly.yml> scripts/zap-nightly.sh`, after the same native build as `scripts/e2e-native.sh`. It runs the scenario first and then the script named in `AHEM_E2E_HOOK` while the stack is still up. It needs `jq`, and reports go to `target/zap/`.
- Hash an admin password without a server or an API key: `ahem admin hash-password` (asks twice without echo, or reads one line with `--stdin`; `--min-length` may raise the 20-character minimum, never lower it).
- Formatting: `formatter-maven-plugin` and `impsort-maven-plugin` run on `process-sources`. Locally they rewrite sources. When the `CI` environment variable is set they only validate and fail the build on unformatted sources. Run `./mvnw process-sources` before committing; never edit formatting by hand to satisfy the check.
- Workflows restore the local Maven repository with `actions/cache/restore` and a `restore-keys` prefix, so a POM change still starts from the previous repository, and only the runs on `main` of `ci.yml` and `docs.yml` save it. Never use the `cache` input of `actions/setup-java`: its key has no fallback, and a build that starts from an empty repository can be refused by Maven Central with 429. `release-perform.yml` and the dependency submission job build without a cache on purpose.

## Tooling

- Scaffold with the Quarkus CLI, never by hand-writing boilerplate: `quarkus create app` or `quarkus create cli` for a new module, `quarkus ext add <extension>` (run inside the module) for a new extension.
- A generated module is adapted to this build afterwards: it inherits `ahem-parent`, drops its own BOM import, plugin versions and wrapper, and moves to the base package.
- Generate into a scratch directory outside the repository when only parts of the output are needed. Scratch output is never committed.

## Documentation

- User-facing documentation is a Roq static site in `docs/`. Pages live under `docs/content/`. When an issue names a path such as `docs/networks/x.md` or `docs/self-hosting.md`, it means the page `docs/content/docs/networks/x.md` or `docs/content/docs/self-hosting.md` in the site, with front matter (`title`, `description`; the `docs` collection already applies the `doc` layout, so `layout` is only set to override it).
- A new page is one file plus one entry in `docs/data/menu.yml`, which drives the sidebar. The site test fails when a menu entry points to a page that does not exist.
- Architecture decision records are the exception: they stay as plain Markdown in `docs/adr/` (outside `content/`), and the site links to them on GitHub.
- `docs/` is a standalone Maven project with its own wrapper. It is not a module of the root reactor, and it follows the Quarkus version the current Roq release supports (Roq 2.2.1 on Quarkus 3.40), not the application's. The native image rules above do not apply to it: nothing from `docs/` ships in the server image.
- Preview with live reload: `roq start` in `docs/` (Roq CLI), or `./mvnw quarkus:dev` in `docs/`. The site is served on http://localhost:8080.
- Test and generate: `QUARKUS_ROQ_GENERATOR_BATCH=true ./mvnw -B package quarkus:run` in `docs/`. The output is `docs/target/roq`.
- Visual identity: the mark is `\a`, the terminal bell escape (the computer clearing its throat), on a tile, and the logotype reads `\ahem`. Palette: honey `#EFA51C` on aubergine ink `#1D1522` and warm paper `#FBF5E9`, with menthol and cherry as accents. Typefaces: JetBrains Mono for the logotype and code, Fraunces for headlines, Atkinson Hyperlegible Next for reading text.
- The palette and the typefaces are CSS custom properties at the top of `docs/web/app.css`, which is the source of truth for the identity. Templates never name a colour or a font. Fonts are bundled from Maven (mvnpm `@fontsource-variable` artifacts in `docs/pom.xml`); the site loads no font or script from an external CDN.
- Logo files live in `docs/public/images/`: `ahem-logo.svg` and `ahem-logo-dark.svg` (logotype for light and dark backgrounds), `ahem-mark.svg` and `ahem-mark-honey.svg` (tile), `favicon.svg`, `favicon.ico` and `apple-touch-icon.png`. They are outlined paths, so they need no font. Do not redraw or recolour them: any other interface of Ahem (the web UI, the CLI banner) reuses these files and the same tokens.
- Diagrams use the Roq diagram plugin, which renders them at build time through a Kroki server: `https://kroki.io` by default, another one through the `KROKI_URL` environment variable.
- Placeholder pages say "Coming with #N" and nothing else. No invented claims.
- `README.md` at the repository root stays short and links to the site sections.

## Supply chain and CI

- Every `uses:` in `.github/workflows` is pinned to a full commit SHA with the version tag in a trailing comment (`# v7`). Every `actions/checkout` sets `persist-credentials: false`, except a job that pushes with the checkout token; that job carries a `zizmor: ignore[artipacked]` comment with its reason.
- Scanner images in the workflow `env:` blocks (`GITLEAKS_IMAGE`, `ACTIONLINT_IMAGE`, `ZIZMOR_IMAGE`, `HADOLINT_IMAGE`, `TRIVY_IMAGE`, `ZAP_IMAGE`) are pinned as `name:tag@sha256:digest`. Renovate updates them.
- `.github/workflows/security.yml` gates: gitleaks over the full history (`.gitleaks.toml` holds the reviewed allowlists, and the job fails when it scans no commits), actionlint and zizmor over the workflows, hadolint over the Dockerfiles (`.hadolint.yaml`), `trivy config` over the Dockerfiles and deployment files, and a weekly Trivy scan of the published `latest` image. `publish-images.yml` scans each built image with Trivy before it is pushed. CodeQL runs through GitHub's default setup, not a workflow file.
- `.github/workflows/zap-nightly.yml` gate (nightly and `workflow_dispatch`, never on pull requests): the passive OWASP ZAP baseline scan of the running native stack, anonymous and with a signed-in web session, fails on any alert of medium risk or higher that `e2e/zap/rules.tsv` does not accept with a reason (`scripts/zap-gate.sh`; no active or full scan). The same job requests every path of `e2e/anonymous-paths.tsv` without credentials and compares the status, and checks that the management port does not answer on the container network: a change to `quarkus.http.auth.permission.*` or a new route changes that list too. The reports are a workflow artifact and never go to the docs site.
- Renovate owns dependency version updates (`renovate.json`, installed as the Mend Renovate GitHub App). Its branches are `chore/renovate-*` and are exempt from the one-issue-one-branch rule. The Quarkus platform is one group, `javaparser-core` is updated by hand to the BOM version, and the `docs/` site follows its own Quarkus version and is never bumped to the application's.
- Never run Trivy's `vuln` scanner over the repository's `pom.xml` files (for example `trivy fs`) unless the local Maven cache is populated: it resolves POMs from Maven Central and gets the machine rate-limited. `trivy config` and `trivy image` are fine.
- Vulnerability reports come in through GitHub private reporting, described in `SECURITY.md`.

## Workflow

- One issue, one branch, one PR. Branch names: `feat/<issue>-<slug>`, `fix/<issue>-<slug>`, `chore/<issue>-<slug>`. Renovate's `chore/renovate-*` branches are the exception.
- The PR body contains `Closes #N`.
- Conventional commits (`feat:`, `fix:`, `chore:`, `docs:`, `test:`, `refactor:`), small and atomic.
- No AI attribution in commits, branches or PRs: no `Co-Authored-By` trailer, no "Generated with" line, no session links.
- Never push to `main`. All changes land through a reviewed PR.

## Architecture

Ports and adapters inside `ahem-server`. Packages under `dev.omatheusmesmo.ahem`:

- `domain`: entities, value objects and business rules. Plain Java.
- `application`: use cases, ports and `@ConfigMapping` interfaces.
- `adapter.in.rest`: REST resources.
- `adapter.in.mcp`: MCP server tools.
- `adapter.in.web`: web UI (Quarkus Qute: templates in `src/main/resources/templates/`, static assets in `META-INF/resources/ui/`, route handlers that call application services). No Jakarta Faces.
- `adapter.in.health`: readiness and liveness checks of our own.
- `adapter.in.security`: authentication mechanisms and identity providers.
- `adapter.out.persistence`: Hibernate ORM and database access.
- `adapter.out.network.<network>`: one package per social network.
- `adapter.out.media`: media handling.

The `domain` and `application` packages never import adapter packages. Adapters depend inward, never on each other.

## Code rules

- Constructor injection for every dependency. No field injection.
- Records as DTOs at every boundary (REST, MCP, CLI, network clients). Shared request and response records live in `ahem-api`.
- Entities never leave the persistence adapter.
- Bean Validation at the API layer.
- Configuration through `@ConfigMapping` interfaces, not scattered `@ConfigProperty` fields.
- No `//` comments. Javadoc only where behaviour is not obvious. Prefer clear names and small methods.
- No fully qualified class names in source: use `import` and simple names (`@Path`, not `@jakarta.ws.rs.Path`). When two types share a name (for example `jakarta.ws.rs.Path` and `java.nio.file.Path`), import the one used most often and qualify only the other.
- No em dashes or en dashes in any prose (code, docs, commits, PRs). Use hyphens, colons or parentheses.

## Native image rules

Every dependency choice must work in a native executable.

- Prefer extensions from the Quarkus platform BOM. A plain library is allowed only when no extension exists and it is known to work in native image.
- No vendor SDKs for social networks. Call their HTTP APIs with `quarkus-rest-client` declarative clients.
- JSON goes through [jjq](https://github.com/Hyperfoil/jjq): `jjq-quarkus` supplies the CDI `JqMapper` and the REST server and client providers. `jjq-quarkus` and `quarkus-jackson` (including `quarkus-rest-jackson` and `quarkus-rest-client-jackson`) cannot share a classpath. Never add a Jackson artifact or import `tools.jackson.*` or `com.fasterxml.jackson.*`. Jackson can still arrive transitively from platform extensions such as `quarkus-smallrye-openapi`, which needs it to generate the OpenAPI document; do not exclude those artifacts without a failing test and an upstream fix.
- Bind JSON to records, never to `Map.class`; use `@JqName` for wire names and `@JqMapped` for compile-time mappings. Keep `jjq-mapper-processor` on the annotation processor path of any module that declares one. `JqMapper` writes null fields by default and serializes `Instant` as ISO-8601; do not change those defaults without a contract test.
- Any class serialized outside a REST resource or REST client signature gets `@RegisterForReflection`. A resource method that sets a status or headers returns `RestResponse<T>`, never a raw `Response`: with `Response` the body type is invisible at build time and its serialization fails in the native executable only.
- Classpath resources read at runtime are listed in `quarkus.native.resources.includes`.
- No dynamic class loading. No `ServiceLoader` for our own code: use CDI `@All List<Port>`. No state created in static initializers (clients, `SecureRandom`, clocks).
- `java.awt` and `javax.imageio` are allowed only in the image transcoding adapter (#22).
- Native images using `quarkus-awt` need the generated `target/*.so` JNI files plus UBI 10 FreeType/fontconfig libraries in the runtime image. Keep the copies in both Dockerfiles and verify them with the container integration test.
- Uploads and downloads stream from disk. A video is never loaded fully into memory. Content-addressed media lives under `ahem.media.root` (`AHEM_MEDIA_ROOT`, default `/data/media`, layout `ab/cd/<sha256>`), with temporary multipart parts under `ahem.media.uploads-dir` (`AHEM_MEDIA_UPLOADS_DIR`). Media probing uses `java.nio` channel reads only (no `java.awt` or `javax.imageio`).
- Instagram JPEG variants use `ahem.media.instagram-jpeg-background` (`AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND`, default `#FFFFFF`) and `ahem.media.instagram-jpeg-quality` (`AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY`, default `0.92`).
- Blocking REST endpoints run on virtual threads through the Quarkus 4 build-time property `quarkus.rest.blocking.signatures.execution.mode=virtual-thread`. Persistence is blocking Hibernate ORM.
- Do not use Vert.x APIs directly unless an issue says so (Vert.x 5 changed them). The one exception is `RateLimitFilter.refuse` (issue #103), which hands the refusal audit row to a worker thread with `RoutingContext.vertx().executeBlocking`, because that row opens a transaction the event loop refuses. No other code calls `executeBlocking`.
- Before using an API from memory, check it against the Quarkus documentation for the project version (Quarkus Agent MCP `quarkus_searchDocs` and `quarkus_skills`). Most examples on the web are for Quarkus 3.
- Every feature has at least one `@QuarkusIntegrationTest`, because that is what runs against the native binary in CI.
- Builder and runtime images are the ones Quarkus 4 generates for UBI 10: `quay.io/quarkus/ubi10-quarkus-mandrel-builder-image:jdk-25` and `quay.io/quarkus/ubi10-quarkus-micro-image:2.0`. Change both together, in `application.properties` and in the Dockerfiles.
- `-march=compatibility` stays on, for arm64 as well, so the binary runs on any ARMv8-A board. Mandrel's serial garbage collector stays too.
- No `--initialize-at-run-time` and no reflection JSON without a failing test that proves the need.
- `io.smallrye.faulttolerance.api.SpiAccess$Holder` is initialized at run time (#159): its provider applies only once ArC is up, and the builder does not order that against the analysis, so build-time initialization failed at random. It needs the three settings together: the build argument, `META-INF/services/io.smallrye.faulttolerance.api.Spi` in `quarkus.native.resources.includes`, and `CdiSpi` registered for reflection. `ObservabilityHealthIT` fails if the run time lookup does not work.
- The native CI job runs on an arm64 runner because arm64 is the deployment architecture. Never build the native image on the Orange Pi itself.
- The runtime image has bash but no curl: the container health check is `ahem-server/src/main/docker/healthcheck.sh`, which reads the management interface (`QUARKUS_MANAGEMENT_HOST` and `QUARKUS_MANAGEMENT_PORT`, default `127.0.0.1:9000`). The native heap is capped with `-Xmx` as the container command.

## Security rules

- Nothing is reachable anonymously except `/oauth/callback/*`, `/public/media/*` and the sign-in page. Health (`/q/health/*`) is served only on the management interface (`quarkus.management.*`, its own port, bound to loopback by default, never published by a compose file and never routed by a reverse proxy or a tunnel); the application listener answers it like any unknown path. The path policy is in `application.properties` (`quarkus.http.auth.permission.*`) and ends with a deny for everything else: a new public path is added there on purpose, never by accident.
- `/api/*`, `/mcp/*` and `/q/openapi` take only an API key (`Authorization: Bearer ahm_...`, mechanism `api-key`). `/ui/*` takes only the form session. Neither opens the other.
- Roles are `reader`, `editor`, `approver` and `admin`, each including the ones before it (`Role.implied()`). Every REST resource method declares its role with `@RolesAllowed` and a constant from `Roles`. Approving, publishing now and retrying need `approver`: default agent keys are at most `editor`, and MCP approval (`#15`) is opt-in (`ahem.mcp.allow-approval=false` by default) and requires an `approver` key plus explicit two-step human confirmation.
- An API key is stored as its SHA-256 only. The secret exists in `CreatedApiKey` and in the creation response, nowhere else: never log it, never put it in an exception message, never return it again.
- Every error response is `application/problem+json` (RFC 9457) through the `quarkus-http-problem` extension, always with `type`, `title`, `status` and `instance`. A new domain or application exception gets a mapper next to the existing ones in `adapter.in.rest` (extend `ExceptionMapperBase`). Unexpected exceptions become a bare 500: nothing from the exception reaches the client.
- Passwords and keys from configuration are validated at startup and never echoed in the error. Password hashing uses Argon2id v1.3 in `ahem-password` (`Argon2idPhc`, backed by BOM-managed `bcprov-jdk18on` low-level `Argon2BytesGenerator`, without registering the JCA provider) with `char[]` inputs, at least 16-byte salts and 32-byte (256-bit) outputs for >=128-bit post-quantum margin, and an upper memory cap for the 256 MB native heap. `Argon2idPasswordHasher` in `ahem-server` is the port adapter that bounds concurrent verifications. The CLI hashes with the same code, so its output is accepted by the server.
- New passwords pass `PasswordPolicy` (`ahem-password`): at least `ahem.security.password.min-length` characters (`AHEM_SECURITY_PASSWORD_MIN_LENGTH`, default 20), at most 128 characters (code points), and not the user name. There are no composition rules (NIST SP 800-63B). The server refuses to start when the minimum is outside 20 to 128, naming the key and never the value. Every rejection says which rule failed and the length found, and never contains the password.
- The admin web UI user is persisted in `app_user` (seeded once from `ahem.admin.username` and `ahem.admin.password-hash` only when empty). Web sessions use encrypted `ahem-session` cookies (`WebSessionAuthenticationMechanism`, scheme `form`) with idle/absolute timeouts, `session_version` revocation ("Sign out everywhere"), RFC 6238 TOTP second factor (`ahem.security.totp.required=true`, `%test` overrides to `false` except in dedicated TOTP tests), 10 Argon2id-hashed single-use recovery codes, login lockout (`AHEM_SECURITY_LOCKOUT_*`): passwords of a user with TOTP are throttled per username and client address (`ClientAddressResolver`) in the bounded in-memory `FailureWindowLimiter` for `ahem.security.lockout.duration`, and every failed sign-in pauses for the same capped `ahem.security.lockout.base-delay`, while second-factor failures and password failures of a user without TOTP lock the account (`app_user.failed_attempts`, `locked_until`); an expired lock or throttle starts a new window; REST `X-Ahem-Totp` failures are counted per API key or OAuth grant in the same limiter and never change the account, so a locked web login does not block them; bounded per-IP rate limiting, step-up verification (`lastTotpVerifiedAt` on web sessions and `X-Ahem-Totp` header on REST when TOTP is enrolled), and an append-only `audit_event` log (`GET /api/v1/admin/audit`, `/ui/audit`, `ahem audit`, MCP `list_audit_events`). Never expose TOTP reset over HTTP. Step-up in the web UI (`StepUpGuard.isWebStepUpFresh()`, window `ahem.security.step-up.max-age`, redirect to `/ui/security/step-up` with a `returnTo` back to the confirmation page) is required before approve, publish now and retry of a single publication, bulk approval at any size, kit import run, account connect and account disconnect; scheduling, editing, unapproving and cancelling do not ask. The bulk approval threshold (`ahem.security.step-up.bulk-approve-threshold`) applies to REST only. Web step-up tests run in a dedicated profile with their own database, so an enrolled admin never reaches the database shared by the other test classes.
- Authenticator replacement (`GET /ui/security/totp`, `POST /ui/security/totp/replace`, `POST /ui/security/totp/confirm`): `GET` never writes to the database. A user without TOTP gets a new secret in the sealed `ahem-totp-enrolment` cookie (`WebSessionCodec.PendingEnrolment`, AES-256-GCM with its own AAD, bound to the user id and to the `session_version` it was issued under, valid 10 minutes, path `/ui/security`). An enrolled user starts a replacement with a `POST` that needs a fresh step-up (`StepUpGuard.isWebStepUpFresh()`, satisfied by a TOTP code or a recovery code on `/ui/security/step-up`). The active secret, `totp_enabled` and the recovery codes stay unchanged until a code from the new secret is confirmed. Confirming needs a fresh step-up as well, is rate limited per user before the freshness check (`ahem.security.rate-limit.totp-confirm-per-minute`, default 5), stores the secret through `KeyProvider`, replaces the recovery codes, increments `session_version` (other sessions are signed out) and reissues the current session cookie. The first enrolment increments it too, on purpose: sessions opened before it only proved the password, and their cookies still say TOTP was not enrolled, so they are signed out as well. A pending cookie copied before a confirm no longer matches the new version and is refused. Audit: `TOTP_ENROLMENT_STARTED` for a replacement start, `TOTP_ENROLLED` or `TOTP_REPLACED` on confirm, `TOTP_ENROLMENT_FAILED` on a wrong code. REST step-up keeps checking the active secret while a replacement is pending.
- HTTP headers: every response carries `X-Content-Type-Options: nosniff`, a `Referrer-Policy` and a `Cross-Origin-Resource-Policy`. The values live in the `quarkus.http.filter.*` groups in `application.properties`, and every path matches exactly one group, because a header set by two groups on one response is sent twice. Public media (`/public/media/*`) has its own sandboxed `Content-Security-Policy` and `no-referrer`. `Cache-Control: no-store` covers the API, MCP, OpenAPI and UI pages, but not static assets or public media. `Strict-Transport-Security` is set by `RequestGuardFilter` only when the resolved request scheme is https. A new public path gets a group on purpose.
- Request bodies: every route is capped at `ahem.request.max-body-size` (`AHEM_REQUEST_MAX_BODY_SIZE`, 1M) by `RequestBodyLimit`, checked before the body is read. Only `POST /api/v1/media` keeps the Quarkus `max-body-size`, and it streams to disk. A chunked body with no `Content-Length` is refused on capped routes, because its size cannot be checked before it is buffered.
- State-changing requests under `/ui/` are refused with a standalone card when `Sec-Fetch-Site` is `cross-site` or when `Origin` is present and is neither the configured `ahem.public-base-url` nor the request's own host and port over http or https (`UiOriginGuard`). Requests with neither header are allowed. The sign-in and TOTP forms rely on this check because they have no CSRF token.
- A configured `quarkus.http.auth.session.encryption-key` must be at least 32 characters, and the server refuses to start otherwise (`WebSessionKeyGuard`). An unset key means a random per-process key.
- Sign-out increments the user's `session_version`, so it ends every web session of that user, including sessions on other devices.
- The bootstrap API key logs a warning at startup, and the readiness check reports it, while it stays active next to other keys (`BootstrapKeyPolicy`).
- Every string and list in a request record of `ahem-api` has a Bean Validation size. A new field needs one too.
- Any `AHEM_*` secret environment variable can be loaded from a file via `AHEM_*_FILE` (`FileSecretConfigSource`, e.g. for Docker secrets). API keys support optional `expires_at` and surface `last_used_at` with a 90-day stale warning.
- OAuth tokens of the connected accounts go through the `CredentialVault` port and nowhere else. They are stored encrypted (AES-256-GCM, the account id and the kind as authenticated data) and no other code reads the `credential` table.
- OAuth providers implement `OAuthProviderPort`, are discovered via CDI `@All List<OAuthProviderPort>`, and read `ahem.public-base-url` and `ahem.networks.<network>.{enabled,client-id,client-secret}` from `OAuthConfig` / `NetworkClientSettings` (`AHEM_PUBLIC_BASE_URL`, `AHEM_NETWORKS_<NETWORK>_*`). Pending authorization states are single-use rows in `oauth_pending` (`OAuthPendingRepository`). The built-in OAuth consent page never preselects `approver` (`OAuthScopeRole.defaultRequestedRole` caps the default at `editor`) and grants `approver` only after a fresh web step-up (`StepUpGuard.isApproverGrantAllowed`: it fails closed without a web session and reads TOTP enrolment from the database; an account without TOTP needs no second factor), with the step-up return target restricted to a local `/oauth/authorize?...` path without control characters. It names the redirect host when it is not loopback. Public dynamic registration is controlled by `ahem.oauth-server.registration-enabled` (`AHEM_OAUTH_SERVER_REGISTRATION_ENABLED`, default `true`); when `false`, `POST /oauth/register` returns an OAuth error and the metadata omits `registration_endpoint`.
- A token in memory is a `Secret`: its `toString()` is a mask and it has no accessor a serializer can find. Call `reveal()` only at the point where the value is sent to the network, and never put the result in a log, an exception message, a response or a record.
- Vault keys are abstracted behind `KeyProvider` (`ahem-vault-spi`), selected with `ahem.vault.provider` (`AHEM_VAULT_PROVIDER`, default `config`). The default `config` provider reads keys from `ahem.vault.keys.<version>` (`AHEM_VAULT_KEYS_<version>`) and `ahem.vault.active-key-version`. A version number is never reused. Removing a key before `POST /api/v1/admin/vault/rotate` has moved its rows makes those credentials unreadable. The optional `vault-transit` provider (`ahem-vault-transit`, enabled only with `-Pvault-transit`) delegates encryption and decryption to HashiCorp Vault or OpenBao Transit over `quarkus-rest-client` + `jjq` (`ahem.vault.transit.*`). Each encrypted row stores its `provider` (`credential.provider`, `app_user.totp_provider`), and `POST /api/v1/admin/vault/migrate` performs resumable, idempotent cross-provider migration with step-up verification and audit logging. When a `KeyProvider` is unavailable (`KeyProviderUnavailableException`), readiness reports DOWN, publishing steps return `Retryable` without tripping network circuit breakers, and nothing is ever stored unencrypted.
- Public media URLs are HMAC-SHA256 tokens (`ahem.public-media.signing-key`, `AHEM_PUBLIC_MEDIA_SIGNING_KEY`) with a default TTL of 15 minutes (`ahem.public-media.ttl`, `AHEM_PUBLIC_MEDIA_TTL`). `GET` and `HEAD /public/media/{token}/{filename}` stream a file only while the publication is `PUBLISHING` and still references the asset. Access logs record the asset id and client address, never the token. A variant name inside the signed payload selects a derived file (the JPEG from image transcoding) when that file exists.
- Client address and scheme come from the request only: `request.remoteAddress()` and `request.scheme()` / `request.isSSL()`, as resolved by Quarkus. Production code never reads forwarding headers directly. Trust in a proxy is configuration (`quarkus.http.proxy.proxy-address-forwarding`, `quarkus.http.proxy.allow-x-forwarded`, `quarkus.http.proxy.trusted-proxies`, `quarkus.http.proxy.x-forwarded-for-index`) and is off by default. Ahem refuses to start when forwarding is on and `quarkus.http.proxy.trusted-proxies` is empty (`ProxyTrustGuard`). Every rate limiter, audit row and public media access log resolves the address through `ClientAddressResolver`, which returns `unknown` when no remote address exists.
- Every redirect whose target comes from a request value is built through `UiRedirectTargets` (`adapter.in.web`), the only accepted way in the web UI: it passes a path under `/ui/` or the `/oauth/authorize?` consent return, and anything else falls back to `/ui/dashboard`.
- Rate limits are Bucket4j buckets (`quarkus-bucket4j` with the Caffeine store) configured under `quarkus.rate-limiter.buckets`, with the numbers in `ahem.security.rate-limit.*` in `application.properties`; tests never override them there (see Testing rules). Every bucket has a name in `RateLimitBuckets`, which names the surface in the refusal. The pre-authentication `RateLimitFilter` enforces the surfaces that must hold before a password hash, a lookup or a body read (web sign-in, anonymous sign-in pages, token, revocation and registration, the OAuth callback instance limit, invalid public media links, 401 responses on API paths). Authenticated `/api/*` traffic is limited per API key or OAuth grant after authentication. `@RateLimited` is kept for the per-address OAuth callback and metadata limits, which need no body read. Every per-key bucket pairs with an `-instance` backstop keyed by `RateLimitBuckets.INSTANCE_KEY`. A refusal is a 429 with `Retry-After`: an `application/problem+json` document (`type`, `title`, `status`, `detail`, `instance`) on API and OAuth paths, and the anonymous auth page (`ui/rate-limited.html`, no nav and no database lookup) on `/ui/*`. A refusal is audited once per bucket and client prefix per `ahem.security.rate-limit.audit-window`, and at most `ahem.security.rate-limit.audit-instance-per-window` rows are written for the whole instance per window; past that cap one summary row (target `rate-limit-audit-cap`) is written per window. The per-key counter store is bounded by `quarkus.rate-limiter.max-size`; the `-instance` buckets are held in memory (one per bucket name, `RateLimitService`), so eviction of per-key counters can never reset a whole-instance limit. A password check that cannot get a hashing slot throws `PasswordHashBusyException` and never counts as a wrong password.
- Tests authenticate with the bootstrap key or with keys created through `ApiKeys` in the test support package. `SecurityTestResource` provides the made-up key and password to the tests and to the packaged application of the integration tests.

## Persistence rules

- Flyway owns the schema. A schema change is a new `V<n>__<name>.sql` in `ahem-server/src/main/resources/db/migration`; a migration that was merged is never edited. `V1__initial_schema.sql` is the squashed baseline of everything before `v1.0.0`; databases created by the earlier `V1` to `V20` chain must be recreated, because Flyway rejects their history. Hibernate only validates (`quarkus.hibernate-orm.schema-management.strategy=validate`).
- The domain model is plain records in `domain`. JPA entities (`*Entity`) live in `adapter.out.persistence`, are mapped to and from the domain by hand in the repository adapters, and never leave that package.
- Repository ports are interfaces in `application.port`. Each is implemented by a `*RepositoryAdapter` that delegates to a package-private Panache repository.
- Entities reference each other by id (`UUID` columns), not by association, except for an aggregate and its own children (a publication and its items).
- Ids are `UUID`s assigned by the application, never generated by the database.
- Enums are stored as strings. Timestamps are `Instant` in code and `timestamptz` in the database. No JSON columns unless an issue says so.
- A table that grows from requests gets a rule in the retention cleanup (`RetentionRule`, `RetentionRepositoryAdapter`, keys under `ahem.retention.*`): a bounded delete with an index that supports it, never a row of an active grant, and audit events only past `ahem.retention.audit-events` (minimum `P30D`). Each batch records `RETENTION_PURGE` in the same transaction. The audit log is append-only for everything else.
- The current time comes from the injected `java.time.Clock` bean, never from `Instant.now()`. The domain takes the time as a parameter.
- A publication carries a `version` for optimistic locking. Saving a stale one throws `ConcurrentUpdateException`: read again and retry, never overwrite.
- A bean meant to be replaced (in tests or by another module) is declared with `@Reserve @Priority(0)` from CDI. `@DefaultBean` is deprecated for removal in Quarkus 4.
- Tests get their PostgreSQL from Dev Services (`postgres:18`), also for `@QuarkusIntegrationTest`. Tests commit their data, so they use fresh random ids and slugs and never assume an empty table: with Testcontainers reuse enabled on a developer machine, the same database serves every run and keeps what earlier runs wrote. A test that needs one particular row looks for it by id or pages through the list.

## Efficiency rules

The target is an 8 GB arm64 single-board computer shared with other services.

- No in-memory caches without a size bound.
- No unbounded queues or thread pools.
- Paginate every list query.
- Stream every file.
- Prefer build-time work over run-time work.
- Do not add an extension without stating what it costs in image size and memory (in the PR description).

## Testing rules

- Test behaviour that can break: business rules, state transitions, HTTP contracts, edge cases.
- No tests for getters or framework boilerplate.
- Social networks are always stubbed with Quarkus WireMock (`io.quarkiverse.wiremock:quarkus-wiremock-test`, `@ConnectWireMock(restClient = ...)` and an injected `WireMock` client).
- Tests never need real credentials.
- `@QuarkusTest` classes have an `@QuarkusIntegrationTest` subclass when the behaviour is reachable over HTTP, so the same assertions run against the packaged application.
- Every test, unit or integration, runs with relaxed rate limits (`RelaxedRateLimits`, applied by `SecurityTestResource`). A test that needs the production or stricter limits declares them in its `QuarkusTestProfile`, which replaces the relaxed values in both modes; do not add a profile only to relax limits.

## Platform terms rules

These rules bind every contributor and agent and come from [ADR 0002: Platform terms](docs/adr/0002-platform-terms.md):

- Official, documented API endpoints only. No scraping, no private or undocumented endpoints, and no browser automation against a network.
- No engagement automation of any kind (likes, follows, replies to third parties, mentions, direct messages). Ahem publishes the owner's own approved content (including self-authored replies inside an owner thread) and reads the owner's metrics, nothing else.
- Explicit human review and approval (`APPROVED`) is required before outward publishing (via Web UI, CLI, REST, or opt-in two-step MCP confirmation). Never ship autonomous unattended posting; never allow `ahem.approval.required=false` to bypass approval for LinkedIn.
- One developer app per network, used only with the maintainer's own accounts (exception: LinkedIn's separate Community Management app per ADR 0001). Never create a second app or key to work around a rate limit or quota.
- Rate limits and quotas are respected, never worked around: honour `Retry-After` and platform rate-limit headers, and never retry a request rejected for policy, duplicate content, permission or copyright reasons.
- Enforce conservative per-account daily publishing caps below documented limits as configuration defaults.
- On account disconnect, revoke tokens where supported and purge stored OAuth tokens, cached profile data and platform-sourced metrics per ADR 0002.
- Every PR for a feature touching a social network must read the network's section in `docs/adr/0002-platform-terms.md` first and list in the PR description each compliance matrix rule that applies and how it is satisfied.

## Definition of done

- `./mvnw -B verify` is green locally and in CI.
- The behaviour is covered by tests.
- Anything marked "believed current", "confirm" or "verify" in the issue was checked against the official documentation, and any difference is written in the PR description.
- `AGENTS.md`, `README.md` and `.env.example` are updated when conventions, configuration keys or commands change.
