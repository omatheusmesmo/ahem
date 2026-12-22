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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.inject.Inject;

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

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.oauth.PkceVerifier;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.support.AuditLogCleanup;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.MutableClock;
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
                Arguments.of("ACCOUNT_DISCONNECTED", "ACCOUNT_DISCONNECTED", "account-id"),
                Arguments.of("VAULT_ROTATED", "VAULT_ROTATED", "v2 (0)"),
                Arguments.of("VAULT_MIGRATED", "VAULT_MIGRATED", "config"),
                Arguments.of("SIGN_OUT_EVERYWHERE", "SIGN_OUT_EVERYWHERE", "admin"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("defaultAlerts")
    void eachDefaultAlertIsSentSigned(String alert, String action, String target) {
        nextWindow();
        String actor = "alert-" + UUID.randomUUID();

        AuditEvent event = record(actor, action, target);

        LoggedRequest request = await(alert, event);
        String body = request.getBodyAsString();
        assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                request.getHeader("X-Ahem-Signature-256"));
        JqValue json = JqValues.parse(body);
        assertEquals(SecurityAlertNotifier.EVENT_NAME, json.getField("event").asText());
        assertEquals("Ahem security alert: " + alert + " from " + ADDRESS, json.getField("text").asText());
        assertEquals(action, json.getField("action").asText());
        assertEquals(actor, json.getField("actor").asText());
        assertEquals("web", json.getField("actorType").asText());
        assertEquals(target, json.getField("target").asText());
        assertEquals("SUCCESS", json.getField("outcome").asText());
        assertEquals(ADDRESS, json.getField("clientAddress").asText());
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
