package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.CHALLENGE_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.csrfFrom;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.encode;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepExecutor;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.RecoveryCode;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * The lock down switch from the browser: who it signs out, what it revokes and who can lift it. It runs on the
 * database of {@link WebStepUpTest}, and every test ends with the lock down row back to "never locked down" and the
 * bootstrap key usable again.
 */
@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@TestProfile(WebStepUpTestProfile.class)
class LockdownSwitchTest {

    private static final String PAGE = "/ui/security/lockdown";
    private static final String REDIRECT_URI = "http://127.0.0.1:8765/callback";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int RECOVERY_CODE_LENGTH = 12;
    private static final Pattern NEW_KEY = Pattern.compile("<code class=\"ui-secret\">(ahm_[A-Za-z0-9_-]+)</code>");

    @Inject
    LockdownService lockdown;

    @Inject
    AppUserService users;

    @Inject
    RecoveryCodeRepository recoveryCodes;

    @Inject
    PasswordHasher hasher;

    @Inject
    OAuthAuthorizationServerService oauthServer;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepExecutor executor;

    @Inject
    FakePublisher publisher;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void enrolAdminOnce() {
        WebStepUpSupport.enrolOnce();
    }

    @AfterEach
    void restore() {
        clock.reset();
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("update lockdown set active = false, entered_at = null,"
                    + " entered_by = null, lifted_at = null, lifted_by = null").executeUpdate();
            entityManager.createNativeQuery("update api_key set revoked_at = null where name = 'bootstrap'")
                    .executeUpdate();
        });
    }

    @Test
    void lockingDownRejectsEarlierSessionsAndOauthTokensAndCodes() {
        String session = signIn();
        String clientId = oauthServer.registerClient("lockdown", List.of(REDIRECT_URI), "none").id();
        IssuedTokens tokens = oauthServer.exchangeAuthorizationCode(authorize(clientId), REDIRECT_URI, clientId,
                VERIFIER);
        String pendingCode = authorize(clientId);
        given().header("Authorization", "Bearer " + tokens.accessToken())
                .when().get("/api/v1/publications")
                .then().statusCode(200);

        ExtractableResponse<Response> entered = enterFromTheBrowser(session, false);

        assertEquals(303, entered.statusCode());
        assertEquals("/ui/login?lockdown=1", WebStepUpSupport.pathAndQuery(entered.header("Location")));
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(302);
        given().header("Authorization", "Bearer " + tokens.accessToken())
                .when().get("/api/v1/publications")
                .then().statusCode(401);
        assertThrows(OAuthProtocolException.class,
                () -> oauthServer.refreshTokens(tokens.refreshToken(), clientId));
        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=50")
                .then().statusCode(200)
                .body("action", hasItem("LOCKDOWN_ENTERED"));

        lift();
        assertThrows(OAuthProtocolException.class,
                () -> oauthServer.exchangeAuthorizationCode(pendingCode, REDIRECT_URI, clientId, VERIFIER));
    }

    @Test
    void noApiKeyIsCreatedFromTheBrowserDuringALockDown() {
        lockdown.enter(false, null, "admin", "web", "127.0.0.1");
        String session = signIn();
        String name = "during-lockdown-" + UUID.randomUUID();

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/access"))
                .formParam("name", name)
                .formParam("role", "reader")
                .when().post("/ui/access/keys/create")
                .then().statusCode(303);

        ApiKeys.asAdmin().when().get("/api/v1/api-keys?size=100")
                .then().statusCode(200)
                .body("name", not(hasItem(name)));
    }

    @Test
    void liftingWithoutAFreshStepUpIsRefused() {
        lockdown.enter(false, null, "admin", "web", "127.0.0.1");
        String session = signIn();
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .body(containsString("Lock down is on"));
        String csrf = csrfFrom(session, PAGE);
        clock.advance(Duration.ofSeconds(10));

        ExtractableResponse<Response> refused = post(session, csrf, PAGE + "/leave");

        assertEquals(303, refused.statusCode());
        assertEquals("/ui/security/step-up?returnTo=" + encode(PAGE),
                WebStepUpSupport.pathAndQuery(refused.header("Location")));
        assertTrue(lockdown.current().active());

        ExtractableResponse<Response> verified = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("returnTo", PAGE)
                .formParam("code", mintRecoveryCode())
                .when().post("/ui/security/step-up")
                .then().statusCode(303)
                .extract();
        ExtractableResponse<Response> lifted = post(verified.cookie(SESSION_COOKIE), csrf, PAGE + "/leave");

        assertEquals(200, lifted.statusCode());
        assertFalse(lockdown.current().active());
    }

    @Test
    void revokingKeysFromTheBrowserRevokesAllOfThemAndLiftingHandsOutANewOne() {
        String session = signIn();

        enterFromTheBrowser(session, true);

        ApiKeys.asAdmin().when().get("/api/v1/admin/lockdown").then().statusCode(401);
        String fresh = signIn();
        ExtractableResponse<Response> lifted = post(fresh, csrfFrom(fresh, PAGE), PAGE + "/leave");
        assertEquals(200, lifted.statusCode());
        String newKey = WebStepUpSupport.extractSingle(NEW_KEY, lifted.asString());
        ApiKeys.withKey(newKey)
                .when().get("/api/v1/admin/lockdown")
                .then().statusCode(200)
                .body("active", equalTo(false));
    }

    @Test
    void revokingKeysOverRestSparesTheCallingKey() {
        String other = ApiKeys.secretWith("reader");

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("revokeApiKeys", true))
                .when().post("/api/v1/admin/lockdown")
                .then().statusCode(200);

        ApiKeys.withKey(other).when().get("/api/v1/admin/lockdown").then().statusCode(401);
        ApiKeys.asAdmin().when().get("/api/v1/admin/lockdown").then().statusCode(200);
    }

    @Test
    void administratorActionsOnUsersNeedTheSecondFactorOfTheAdministrator() {
        String path = "/api/v1/admin/users/" + UUID.randomUUID();
        for (String action : new String[] { "/disable", "/enable" }) {
            ApiKeys.asAdmin().when().post(path + action)
                    .then().statusCode(403).body("type", equalTo("urn:ahem:problem:step-up-required"));
        }
        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("email", "step-up-" + UUID.randomUUID() + "@example.org", "role", "reader"))
                .when().post("/api/v1/admin/invitations")
                .then().statusCode(403).body("type", equalTo("urn:ahem:problem:step-up-required"));
    }

    @Test
    void noStepStartsAfterTheLockDownIsEntered() {
        UUID id = approvedPublication();
        publisher.scriptFor(id).intercept(0, context -> {
            lockdown.enter(false, null, "admin", "web", "127.0.0.1");
            return StepResult.Done.of("ext-0");
        });

        executor.execute(id, "lockdown-test");

        assertEquals(1, publisher.callsFor(id).size());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(id).orElseThrow().status());
    }

    private UUID approvedPublication() {
        Instant now = clock.instant();
        String handle = "lockdown-" + UUID.randomUUID();
        UUID account = accounts
                .save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, handle, "@lockdown", "Lockdown",
                        AccountStatus.ACTIVE, now, now))
                .id();
        Publication draft = Publication.draft(UUID.randomUUID(), Owners.admin(), null, account, PublicationFormat.X_THREAD,
                false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Lock down body")), now);
        return publications.save(draft.scheduledFor(now, now)
                .transitionTo(PublicationStatus.SCHEDULED, now)
                .transitionTo(PublicationStatus.APPROVED, now)).id();
    }

    private String authorize(String clientId) {
        return oauthServer.issueAuthorizationCode(users.bootstrapAdmin().orElseThrow().id(), clientId, REDIRECT_URI, CHALLENGE,
                "S256", null, Role.READER);
    }

    private void lift() {
        AppUser admin = users.bootstrapAdmin().orElseThrow();
        lockdown.lift(admin.id(), admin.sessionVersion(), admin.username(), "127.0.0.1");
    }

    private String mintRecoveryCode() {
        String code = ThreadLocalRandom.current().ints(RECOVERY_CODE_LENGTH, 0, RECOVERY_ALPHABET.length())
                .mapToObj(index -> String.valueOf(RECOVERY_ALPHABET.charAt(index)))
                .collect(Collectors.joining());
        AppUser admin = users.bootstrapAdmin().orElseThrow();
        recoveryCodes.save(new RecoveryCode(UUID.randomUUID(), admin.id(), hasher.hash(code.toCharArray()), null,
                Instant.now()));
        return code;
    }

    private String signIn() {
        String challenge = WebStepUpSupport.postPassword().cookie(CHALLENGE_COOKIE);
        return given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, challenge)
                .formParam("code", mintRecoveryCode())
                .when().post("/ui/login/totp")
                .then().statusCode(302)
                .extract()
                .cookie(SESSION_COOKIE);
    }

    private static ExtractableResponse<Response> enterFromTheBrowser(String session, boolean revokeApiKeys) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, PAGE))
                .formParam("revokeApiKeys", revokeApiKeys)
                .when().post(PAGE + "/enter")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> post(String session, String csrf, String path) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .when().post(path)
                .then()
                .extract();
    }
}
