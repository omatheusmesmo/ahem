package dev.omatheusmesmo.ahem.application.notify;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_USERNAME;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.oauth.PkceVerifier;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.AuditedAccount;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.AuditLogCleanup;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import dev.omatheusmesmo.ahem.support.Versions;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@QuarkusTestResource(WebhookTestResource.class)
class SecurityAlertNotifierTest {

    private static final Instant FAR_FUTURE = Instant.parse("2090-01-01T00:00:00Z");
    private static final AtomicInteger SLOT = new AtomicInteger();
    private static final String ADDRESS = "203.0.113.7";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Inject
    OwnerScope ownerScope;

    @Inject
    AuditService audit;

    @Inject
    MutableClock clock;

    @Inject
    AppUserService users;

    @Inject
    PublicationRepository publications;

    @Inject
    PostRepository posts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    SocialAccountRepository accounts;

    @BeforeEach
    void setUp() {
        webhookServer.resetAll();
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        AuditLogCleanup.deleteEventsAfter(Instant.now().plus(Duration.ofDays(1)));
    }

    static Stream<Arguments> defaultAlerts() {
        return Stream.of(
                Arguments.of("LOGIN_LOCKED", "LOGIN_LOCKED", "password"),
                Arguments.of("LOGIN_NEW_ADDRESS", "LOGIN_SUCCESS", "password"),
                Arguments.of("TOTP_ENROLLED", "TOTP_ENROLLED", "totp"),
                Arguments.of("TOTP_REPLACED", "TOTP_REPLACED", "totp"),
                Arguments.of("RECOVERY_CODE_USED", "STEP_UP_VERIFIED", "recovery-code"),
                Arguments.of("RECOVERY_CODE_USED", "LOGIN_SUCCESS", "recovery-code proxy=owner@example.com"),
                Arguments.of("LOGIN_PROXY_MISMATCH", "LOGIN_PROXY_MISMATCH", "password proxy=other@example.com"),
                Arguments.of("API_KEY_CREATED", "API_KEY_CREATED", "key-id"),
                Arguments.of("API_KEY_REVOKED", "API_KEY_REVOKED", "key-id"),
                Arguments.of("OAUTH_APPROVER_GRANTED", "OAUTH_APPROVER_GRANTED", "client-id"),
                Arguments.of("OAUTH_DEVICE_APPROVED", "OAUTH_DEVICE_APPROVED", "client-id"),
                Arguments.of("ACCOUNT_DISCONNECTED", "ACCOUNT_DISCONNECTED", "account-id"),
                Arguments.of("VAULT_ROTATED", "VAULT_ROTATED", "v2 (0)"),
                Arguments.of("VAULT_MIGRATED", "VAULT_MIGRATED", "config"),
                Arguments.of("SIGN_OUT_EVERYWHERE", "SIGN_OUT_EVERYWHERE", "admin"),
                Arguments.of("PUBLICATION_PUBLISH_NOW", "PUBLICATION_PUBLISH_NOW", "publication-id"),
                Arguments.of("PUBLICATION_APPROVED_DUE", "PUBLICATION_APPROVED_DUE", "publication-id"),
                Arguments.of("KIT_IMPORTED", "KIT_IMPORTED", "series-slug"),
                Arguments.of("ACCOUNT_CONNECTED", "ACCOUNT_CONNECTED", "account-id"),
                Arguments.of("STEP_UP_NEW_ADDRESS", "STEP_UP_VERIFIED", "totp"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("defaultAlerts")
    void eachDefaultAlertIsSentSigned(String alert, String action, String target) {
        nextWindow();
        String actor = "alert-" + UUID.randomUUID();

        AuditEvent event = "KIT_IMPORTED".equals(action)
                ? audit.recordFor(Owners.admin(), actor, "web", action, target, "SUCCESS", ADDRESS)
                : record(actor, action, target);

        LoggedRequest request = await(alert, event);
        String body = request.getBodyAsString();
        assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                request.getHeader("X-Ahem-Signature-256"));
        JqValue json = JqValues.parse(body);
        assertEquals(SecurityAlertNotifier.EVENT_NAME, json.getField("event").asText());
        AlertNotice notice = AlertNotice.valueOf(alert);
        assertEquals(notice.sentenceFrom(ADDRESS), json.getField("text").asText());
        JqValue card = json.getField("attachments").getElement(0);
        assertEquals(notice.severity().colour(), card.getField("color").asText());
        assertEquals(notice.title(), card.getField("title").asText());
        assertEquals(action, json.getField("action").asText());
        assertEquals(actor, json.getField("actor").asText());
        assertEquals("web", json.getField("actorType").asText());
        assertEquals(target, json.getField("target").asText());
        assertEquals("SUCCESS", json.getField("outcome").asText());
        assertEquals(ADDRESS, json.getField("clientAddress").asText());
    }

    @Test
    void anUntrustedActorIsOnlyShownAsACodeSpanInAField() {
        nextWindow();
        String actor = "@everyone <!channel> " + UUID.randomUUID();

        AuditEvent event = record(actor, "API_KEY_CREATED", "key-id");

        JqValue json = JqValues.parse(await("API_KEY_CREATED", event).getBodyAsString());
        assertEquals("An API key was created from " + ADDRESS, json.getField("text").asText());
        JqValue card = json.getField("attachments").getElement(0);
        assertFalse(card.getField("title").asText().contains("@everyone"));
        JqValue who = card.getField("fields").getElement(0);
        assertEquals("Who", who.getField("title").asText());
        assertEquals(ChatText.code(actor), who.getField("value").asText());
        assertTrue(who.getField("short").booleanValue());
    }

    @Test
    void anAlertNamesTheOwnerOfTheKeyThatActed() {
        nextWindow();
        AppUser owner = ownerScope.acrossOwners(() -> users.bootstrapAdmin().orElseThrow());
        String lookalike = "api-key:twin-" + UUID.randomUUID();

        AuditEvent event = audit.recordFor(owner.id(), lookalike, "api-key", "API_KEY_CREATED", "key-id", "SUCCESS",
                ADDRESS);

        JqValue json = JqValues.parse(await("API_KEY_CREATED", event).getBodyAsString());
        assertEquals(lookalike, json.getField("actor").asText());
        assertEquals(owner.username(), json.getField("actorUser").asText());
    }

    @Test
    void repeatedFailedSignInsAlertOnceWhenTheThresholdIsReached() {
        nextWindow();
        List<AuditEvent> below = Stream.of("LOGIN_FAILED", "LOGIN_TOTP_FAILED", "LOGIN_FAILED", "LOGIN_FAILED")
                .map(action -> record("failing-" + UUID.randomUUID(), action, "password"))
                .toList();
        awaitSentinel();
        below.forEach(event -> assertNotSent("REPEATED_LOGIN_FAILURES", event));

        AuditEvent fifth = record("failing-" + UUID.randomUUID(), "LOGIN_FAILED", "password");
        await("REPEATED_LOGIN_FAILURES", fifth);

        AuditEvent sixth = record("failing-" + UUID.randomUUID(), "LOGIN_FAILED", "password");
        awaitSentinel();
        assertNotSent("REPEATED_LOGIN_FAILURES", sixth);
    }

    @Test
    void lockedAccountAlertsOncePerWindow() {
        nextWindow();
        String actor = "locked-" + UUID.randomUUID();
        await("LOGIN_LOCKED", record(actor, "LOGIN_LOCKED", "password"));

        AuditEvent again = record(actor, "LOGIN_LOCKED", "password");
        awaitSentinel();
        assertNotSent("LOGIN_LOCKED", again);
    }

    @Test
    void signInAlertsOnlyForAnAddressNotSeenInTheLookback() {
        nextWindow();
        String actor = "traveller-" + UUID.randomUUID();
        await("LOGIN_NEW_ADDRESS", record(actor, "LOGIN_SUCCESS", "password"));

        clock.advance(Duration.ofDays(29));
        AuditEvent seen = record(actor, "LOGIN_SUCCESS", "totp");
        awaitSentinel();
        assertNotSent("LOGIN_NEW_ADDRESS", seen);

        clock.advance(Duration.ofDays(31));
        await("LOGIN_NEW_ADDRESS", record(actor, "LOGIN_SUCCESS", "password"));
    }

    @Test
    void stepUpAlertsOnlyForAnAddressTheUserDidNotAuthenticateFrom() {
        nextWindow();
        AppUser owner = Rows.across(() -> users.bootstrapAdmin()).orElseThrow();
        String address = "198.51.100." + SLOT.get();
        audit.recordFor(owner.id(), owner.username(), "web", "LOGIN_FAILED", "password", "FAILURE", address);
        await("STEP_UP_NEW_ADDRESS", stepUp(owner, address));

        clock.advance(Duration.ofDays(29));
        AuditEvent seen = stepUp(owner, address);
        awaitSentinel();
        assertNotSent("STEP_UP_NEW_ADDRESS", seen);

        clock.advance(Duration.ofDays(31));
        await("STEP_UP_NEW_ADDRESS", stepUp(owner, address));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("outwardOperations")
    void outwardPublicationAlertsCarryTheTitleAndNeverTheText(String alert, String operation) {
        String title = "Alert title " + UUID.randomUUID();
        String text = "post-body-" + UUID.randomUUID();
        UUID publication = publication(title, text, Instant.now().minusSeconds(60));

        ApiKeys.asAdmin()
                .when().post("/api/v1/publications/" + publication + operation + "version=" + Versions.of(publication))
                .then().statusCode(200);

        LoggedRequest request = awaitMatching(json -> alert.equals(json.getField("alert").asText())
                && publication.toString().equals(json.getField("publicationId").asText()));
        String body = request.getBodyAsString();
        assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                request.getHeader("X-Ahem-Signature-256"));
        assertEquals(title, JqValues.parse(body).getField("title").asText());
        assertFalse(body.contains(text), "The alert carries the post text");
        assertFalse(body.contains(SecurityTestResource.ADMIN_KEY), "The alert carries the API key");
        ApiKeys.asAdmin().when().post("/api/v1/publications/" + publication + "/cancel");
    }

    static Stream<Arguments> outwardOperations() {
        return Stream.of(
                Arguments.of("PUBLICATION_PUBLISH_NOW", "/publish-now?"),
                Arguments.of("PUBLICATION_APPROVED_DUE", "/approve?force=true&"));
    }

    @Test
    void bulkApprovalAlertsOnlyForThePublicationsThatWereDue() {
        UUID due = publication("Bulk due", "Bulk body", Instant.now().minusSeconds(60));
        UUID later = publication("Bulk later", "Bulk body", Instant.now().plus(Duration.ofDays(30)));

        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of("ids", List.of(due, later), "force", true, "reviewed", Versions.reviewed(due, later)))
                .when().post("/api/v1/publications/approve")
                .then().statusCode(200);

        awaitMatching(alertAbout("PUBLICATION_APPROVED_DUE", "publicationId", due.toString()));
        awaitSentinel();
        assertTrue(alerts(alertAbout("PUBLICATION_APPROVED_DUE", "publicationId", later.toString())).isEmpty(),
                "A publication approved ahead must not alert");
        ApiKeys.asAdmin().when().post("/api/v1/publications/" + due + "/cancel");
        ApiKeys.asAdmin().when().post("/api/v1/publications/" + later + "/cancel");
    }

    @Test
    void importingAKitAlertsWithoutThePostTextAndADryRunDoesNot() throws IOException {
        Instant now = Instant.now();
        String slug = "alert-kit-" + UUID.randomUUID().toString().substring(0, 8);
        String handle = "@" + slug;
        String text = "kit-body-" + UUID.randomUUID();
        Rows.across(() -> accounts.save(
                new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, slug, handle, "Kit", AccountStatus.ACTIVE, now,
                        now)));
        Path kit = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class)).resolve(slug);
        Path thread = Files.createDirectories(kit.resolve("post-01-launch").resolve("1-x-thread"));
        Files.writeString(kit.resolve("ahem.json"), """
                {"series": {"slug": "%s", "title": "Alert kit", "timezone": "UTC"}, "accounts": {"x": "%s"}}
                """.formatted(slug, handle));
        Files.writeString(thread.resolve("1-post.txt"), text);

        importKit(slug, true);
        awaitSentinel();
        assertTrue(alerts(alertAbout("KIT_IMPORTED", "target", slug)).isEmpty(), "A dry run must not alert");

        importKit(slug, false);
        LoggedRequest request = awaitMatching(alertAbout("KIT_IMPORTED", "target", slug));
        String body = request.getBodyAsString();
        assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                request.getHeader("X-Ahem-Signature-256"));
        assertFalse(body.contains(text), "The alert carries the post text");
    }

    @Test
    void anotherUsersPublicationIsAlertedWithoutItsTitle() {
        TestUser other = TestUsers.create("approver");
        String title = "Private title " + UUID.randomUUID();
        UUID publication = publication(other.id(), title, "Private body", Instant.now().plus(Duration.ofDays(30)));

        AuditEvent event = audit.recordFor(other.id(), other.username(), "web", "PUBLICATION_PUBLISH_NOW",
                publication.toString(), "SUCCESS", ADDRESS);

        String body = await("PUBLICATION_PUBLISH_NOW", event).getBodyAsString();
        assertEquals(publication.toString(), JqValues.parse(body).getField("publicationId").asText());
        assertFalse(body.contains(title), "The operator sees the title of another user's post");
    }

    @Test
    void anotherUsersKitImportIsAlertedWithoutItsSlug() {
        TestUser other = TestUsers.create("editor");
        String slug = "private-kit-" + UUID.randomUUID().toString().substring(0, 8);

        TestUsers.withBearer(other.authorize("editor").accessToken())
                .contentType(ContentType.JSON)
                .body(Map.of("descriptor", Map.of("series", Map.of("slug", slug, "title", "Private series")),
                        "startDate", "2028-03-01", "dryRun", false))
                .when().post("/api/v1/kits/import")
                .then().statusCode(200);

        String body = awaitMatching(alertAbout("KIT_IMPORTED", "actorUser", other.username())).getBodyAsString();
        assertFalse(body.contains(slug), "The operator sees the series slug of another user");
    }

    @Test
    void approverConsentIsAuditedAndAlerted() {
        String redirect = "http://127.0.0.1:8765/callback";
        String challenge = PkceVerifier.computeChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk");
        String clientId = given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"alert-" + UUID.randomUUID() + "\",\"redirect_uris\":[\"" + redirect
                        + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(201)
                .extract().path("client_id");
        String session = signIn().cookie("ahem-session");
        String consent = given().cookie("ahem-session", session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirect)
                .queryParam("code_challenge", challenge)
                .queryParam("code_challenge_method", "S256")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .extract().asString();
        Matcher csrf = CSRF_PATTERN.matcher(consent);
        assertTrue(csrf.find());

        given().redirects().follow(false)
                .cookie("ahem-session", session)
                .formParam("csrf-token", csrf.group(1))
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", redirect)
                .formParam("code_challenge", challenge)
                .formParam("code_challenge_method", "S256")
                .formParam("role", "approver")
                .when().post("/oauth/authorize")
                .then()
                .statusCode(302);

        awaitMatching(json -> "OAUTH_APPROVER_GRANTED".equals(json.getField("alert").asText())
                && clientId.equals(json.getField("target").asText()));
    }

    @Test
    void anOperatorAccountIsNamedByNetworkAndItsHandleStaysInsideACodeSpan() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SocialAccount account = account(Owners.freshAdmin(),
                "@everyone <!channel> `" + suffix + "` [x](https://evil.example)", "Alerts");

        AuditEvent event = recordAccount("connector-" + suffix, "ACCOUNT_CONNECTED", account);

        JqValue json = JqValues.parse(await("ACCOUNT_CONNECTED", event).getBodyAsString());
        assertEquals("An Instagram account was connected from " + ADDRESS, json.getField("text").asText());
        assertEquals(account.id().toString(), json.getField("target").asText());
        assertEquals(List.of("Who", "Address", "Network", "Account", "When"), fieldTitles(json));
        assertEquals("Instagram", fieldValue(json, 2));
        assertEquals("`@everyone \u2039!channel\u203a " + suffix + " [x](https://evil.example)`",
                fieldValue(json, 3));
    }

    @Test
    void anotherUsersAccountIsNotNamed() {
        TestUser other = TestUsers.create("approver");
        String handle = "private-" + UUID.randomUUID();
        SocialAccount account = account(other.id(), handle, "Alerts");

        AuditEvent event = recordAccount(other.username(), "ACCOUNT_DISCONNECTED", account);

        String body = await("ACCOUNT_DISCONNECTED", event).getBodyAsString();
        JqValue json = JqValues.parse(body);
        assertEquals("A social account was disconnected from " + ADDRESS, json.getField("text").asText());
        assertEquals(List.of("Who", "Address", "Target", "When"), fieldTitles(json));
        assertEquals(account.id().toString(), json.getField("target").asText());
        assertFalse(body.contains(handle), "The operator sees the handle of another user");
        assertFalse(body.contains("Instagram"), "The operator sees the network of another user");
    }

    @Test
    void aDisconnectedAccountIsNamedInTheAlertButItsHandleIsNotStored() {
        nextWindow();
        String handle = "@everyone\n<!here> " + UUID.randomUUID() + " " + "a".repeat(300);
        SocialAccount account = account(Owners.freshAdmin(), handle, "Alerts");

        AuditEvent event = recordAccount("disconnector", "ACCOUNT_DISCONNECTED", account);

        JqValue json = JqValues.parse(await("ACCOUNT_DISCONNECTED", event).getBodyAsString());
        assertEquals("An Instagram account was disconnected from " + ADDRESS, json.getField("text").asText());
        assertEquals(List.of("Who", "Address", "Network", "Account", "When"), fieldTitles(json));
        String shown = fieldValue(json, 3);
        assertEquals(ChatText.code(handle), shown);
        assertFalse(shown.contains("\n") || shown.contains("<"), shown);
        assertTrue(shown.length() <= ChatText.MAX_LENGTH + "`...`".length(), shown);
        AuditEvent stored = Rows.across(() -> audit.list(new PageRequest(0, PageRequest.MAX_SIZE))).stream()
                .filter(found -> found.id().equals(event.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(account.id() + " Instagram", stored.target());
        assertNull(stored.account());
        assertFalse(AuditedAccount.of(account).toString().contains("everyone"));
    }

    @Test
    void theDisplayNameStandsInForAHandleWithNothingToShow() {
        UUID admin = Owners.freshAdmin();

        AuditEvent named = recordAccount("namer", "ACCOUNT_CONNECTED", account(admin, "\u200b", "Example Person"));
        AuditEvent unnamed = recordAccount("namer", "ACCOUNT_CONNECTED", account(admin, "\u200b", null));

        JqValue withName = JqValues.parse(await("ACCOUNT_CONNECTED", named).getBodyAsString());
        assertEquals("`Example Person`", fieldValue(withName, 3));
        JqValue networkOnly = JqValues.parse(await("ACCOUNT_CONNECTED", unnamed).getBodyAsString());
        assertEquals(List.of("Who", "Address", "Network", "When"), fieldTitles(networkOnly));
    }

    static Stream<Arguments> brokenWebhooks() {
        return Stream.of(
                Arguments.of("slow", aResponse().withStatus(200).withFixedDelay(8_000)),
                Arguments.of("failing", aResponse().withStatus(500)),
                Arguments.of("unreachable", aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    }

    /**
     * The earlier sign-ins of the shared admin are removed, so that this one comes from a new address and alerts. The
     * clock stays real, because the login rate limiter would keep a window opened in the future.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("brokenWebhooks")
    void brokenWebhookDoesNotDelayOrFailSignIn(String name, ResponseDefinitionBuilder answer) {
        AuditLogCleanup.deleteSignInsOf(ADMIN_USERNAME);
        webhookServer.resetAll();
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(answer));

        long started = System.nanoTime();
        ExtractableResponse<Response> signedIn = signIn();
        Duration taken = Duration.ofNanos(System.nanoTime() - started);

        assertTrue(URI.create(signedIn.header("Location")).getPath().endsWith("/ui/dashboard"));
        assertTrue(taken.compareTo(Duration.ofMillis(2_500)) < 0, name + " webhook delayed sign-in: " + taken);
        awaitMatching(json -> "LOGIN_NEW_ADDRESS".equals(json.getField("alert").asText())
                && ADMIN_USERNAME.equals(json.getField("actor").asText()));
    }

    /**
     * Moves the clock far from every earlier test, so that counter windows have expired and the lookback is empty.
     */
    private void nextWindow() {
        clock.fix(FAR_FUTURE.plus(Duration.ofDays(100L * SLOT.incrementAndGet())));
    }

    private AuditEvent record(String actor, String action, String target) {
        return audit.record(actor, "web", action, target, "SUCCESS", ADDRESS);
    }

    private AuditEvent stepUp(AppUser user, String address) {
        return audit.recordFor(user.id(), user.username(), "web", "STEP_UP_VERIFIED", "totp", "SUCCESS", address);
    }

    private static void importKit(String path, boolean dryRun) {
        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of("path", path, "startDate", "2028-03-01", "dryRun", dryRun))
                .when().post("/api/v1/kits/import-path")
                .then().statusCode(200);
    }

    private static Predicate<JqValue> alertAbout(String alert, String field, String value) {
        return json -> alert.equals(json.getField("alert").asText()) && value.equals(json.getField(field).asText());
    }

    private static SocialAccount account(UUID owner, String handle, String displayName) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        return new SocialAccount(id, owner, Network.INSTAGRAM, "alerts-" + id, handle, displayName,
                AccountStatus.ACTIVE, now, now);
    }

    private AuditEvent recordAccount(String actor, String action, SocialAccount account) {
        return audit.recordAccount(actor, "web", action, account, "SUCCESS", ADDRESS);
    }

    private static List<String> fieldTitles(JqValue json) {
        return json.getField("attachments").getElement(0).getField("fields").asList().stream()
                .map(field -> field.getField("title").asText())
                .toList();
    }

    private static String fieldValue(JqValue json, int index) {
        return json.getField("attachments").getElement(0).getField("fields").getElement(index).getField("value").asText();
    }

    private UUID publication(String title, String text, Instant slot) {
        return publication(Owners.admin(), title, text, slot);
    }

    private UUID publication(UUID owner, String title, String text, Instant slot) {
        return Rows.across(() -> storePublication(owner, title, text, slot));
    }

    private UUID storePublication(UUID owner, String title, String text, Instant slot) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), owner, "alerts-" + id, "Alerts",
                ZoneOffset.UTC));
        Post post = posts.save(owner, new Post(UUID.randomUUID(), series.id(), 1, "alert", title, null));
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), owner, Network.X, "alerts-" + id, "@alerts-" + id,
                "Alerts", AccountStatus.ACTIVE, now, now)).id();
        Publication scheduled = Publication.draft(id, owner, post.id(), account, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, text)), now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now);
        return publications.save(scheduled).id();
    }

    private static ExtractableResponse<Response> signIn() {
        return given().redirects().follow(false)
                .formParam("j_username", ADMIN_USERNAME)
                .formParam("j_password", ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(302)
                .extract();
    }

    private void awaitSentinel() {
        await("API_KEY_CREATED", record("sentinel", "API_KEY_CREATED", "sentinel"));
    }

    private LoggedRequest await(String alert, AuditEvent event) {
        return awaitMatching(matches(alert, event));
    }

    private void assertNotSent(String alert, AuditEvent event) {
        assertTrue(alerts(matches(alert, event)).isEmpty(), "Unexpected " + alert + " alert");
    }

    private static Predicate<JqValue> matches(String alert, AuditEvent event) {
        return json -> alert.equals(json.getField("alert").asText())
                && event.id().toString().equals(json.getField("eventId").asText());
    }

    private LoggedRequest awaitMatching(Predicate<JqValue> wanted) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            List<LoggedRequest> found = alerts(wanted);
            if (!found.isEmpty()) {
                return found.getFirst();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return fail("No matching security alert arrived");
    }

    private List<LoggedRequest> alerts(Predicate<JqValue> wanted) {
        return webhookServer.findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))
                .withHeader("X-Ahem-Event", equalTo(SecurityAlertNotifier.EVENT_NAME)))
                .stream()
                .filter(request -> wanted.test(JqValues.parse(request.getBodyAsString())))
                .toList();
    }
}
