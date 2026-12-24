package dev.omatheusmesmo.ahem.adapter.in.web;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.csrfFrom;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.encode;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.waitPastStepUpWindow;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * The web UI asks for a fresh TOTP verification before the outward actions. Each test first shows that
 * a fresh session goes through, then waits out the window and shows that the same request is sent to the
 * step-up page and changes nothing. Every test logs in with its own recovery code, so the admin's TOTP
 * state is never changed after the enrolment.
 */
@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@TestProfile(WebStepUpTestProfile.class)
class WebStepUpTest {

    private static final String PUBLICATION_PAGE = "/ui/publication?id=";
    private static final String STEP_UP_PREFIX = "/ui/security/step-up?returnTo=";
    private static final AtomicInteger DAY_OFFSET = new AtomicInteger();
    private static WebStepUpSupport.Enrolment enrolment;

    WireMock wiremock;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @BeforeEach
    void enrolAdminOnce() {
        enrolment = WebStepUpSupport.enrolOnce();
    }

    @Test
    void approveNeedsFreshStepUpAndChangesNothingWhenStale() {
        UUID fresh = scheduledPublication();
        UUID stale = scheduledPublication();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> approved = postAction(session, fresh, "approve");
        assertEquals(303, approved.statusCode());
        assertTrue(approved.header("Location").contains(PUBLICATION_PAGE + fresh));
        assertEquals(PublicationStatus.APPROVED, status(fresh));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = postAction(session, stale, "approve");
        assertStepUpRedirect(refused, "/ui/publication/confirm?id=" + stale + "&action=approve&version=" + version(stale));
        assertEquals(PublicationStatus.SCHEDULED, status(stale));
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void schedulingAsApproverNeedsFreshStepUpAndKeepsTheTypedTime() {
        Publication publication = scheduled();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        waitPastStepUpWindow();
        String slot = "2031-03-04T09:00";

        ExtractableResponse<Response> response = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/publications"))
                .formParam("id", publication.id().toString())
                .formParam("version", Long.toString(publication.version()))
                .formParam("localDateTime", slot)
                .when().post("/ui/publication/schedule")
                .then()
                .extract();

        assertStepUpRedirect(response, PUBLICATION_PAGE + publication.id() + "&localDateTime=" + encode(slot));
        Publication unchanged = publications.findByIdAcrossOwners(publication.id()).orElseThrow();
        assertEquals(PublicationStatus.SCHEDULED, unchanged.status());
        assertEquals(publication.scheduledAt(), unchanged.scheduledAt());
        given().cookie(SESSION_COOKIE, session)
                .urlEncodingEnabled(false)
                .when().get(PUBLICATION_PAGE + publication.id() + "&localDateTime=" + encode(slot))
                .then()
                .statusCode(200)
                .body(containsString("value=\"" + slot + "\""));
    }

    @Test
    void publishNowNeedsFreshStepUpAndChangesNothingWhenStale() {
        UUID fresh = scheduledPublication();
        UUID stale = scheduledPublication();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> published = postAction(session, fresh, "publish_now");
        assertEquals(303, published.statusCode());
        assertTrue(published.header("Location").contains(PUBLICATION_PAGE + fresh));
        assertNotEquals(PublicationStatus.SCHEDULED, status(fresh));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = postAction(session, stale, "publish_now");
        assertStepUpRedirect(refused, "/ui/publication/confirm?id=" + stale + "&action=publish_now&version="
                + version(stale));
        assertEquals(PublicationStatus.SCHEDULED, status(stale));
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void retryNeedsFreshStepUpAndChangesNothingWhenStale() {
        UUID fresh = failedPublication();
        UUID stale = failedPublication();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> retried = postAction(session, fresh, "retry");
        assertEquals(303, retried.statusCode());
        assertTrue(retried.header("Location").contains(PUBLICATION_PAGE + fresh));
        assertEquals(PublicationStatus.APPROVED, status(fresh));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = postAction(session, stale, "retry");
        assertStepUpRedirect(refused, "/ui/publication/confirm?id=" + stale + "&action=retry&version=" + version(stale));
        assertEquals(PublicationStatus.FAILED, status(stale));
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void kitImportRunNeedsFreshStepUpAndImportsNothingWhenStale() throws IOException {
        String freshKit = writeKit();
        String staleKit = "web-step-up-stale-" + UUID.randomUUID().toString().substring(0, 8);
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> imported = runImport(session, freshKit);
        assertEquals(303, imported.statusCode());
        assertTrue(WebStepUpSupport.pathAndQuery(imported.header("Location")).startsWith("/ui/import"));
        assertTrue(imported.header("Location").contains("flash=import-finished"), imported.header("Location"));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = runImport(session, staleKit);
        assertStepUpRedirect(refused, "/ui/import");
        ApiKeys.asAdmin()
                .when().get("/api/v1/series/" + staleKit)
                .then().statusCode(404);
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void bulkApproveAsksAtAnySizeAndChangesNothingWhenStale() {
        UUID fresh = scheduledPublication();
        UUID stale = scheduledPublication();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> approved = bulkApprove(session, fresh);
        assertEquals(303, approved.statusCode());
        assertTrue(WebStepUpSupport.pathAndQuery(approved.header("Location")).startsWith("/ui/publications"));
        assertEquals(PublicationStatus.APPROVED, status(fresh));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = bulkApprove(session, stale);
        assertStepUpRedirect(refused, "/ui/publications/bulk-confirm?id=" + stale);
        assertEquals(PublicationStatus.SCHEDULED, status(stale));
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void connectNeedsFreshStepUpAndStartsNothingWhenStale() {
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ExtractableResponse<Response> started = connect(session);
        assertEquals(303, started.statusCode());
        assertTrue(started.header("Location").contains("authorize"));
        assertTrue(accountsPage(session).contains("name=\"clientSecret\""));

        waitPastStepUpWindow();
        ExtractableResponse<Response> refused = connect(session);
        assertStepUpRedirect(refused, "/ui/accounts/connect/X");
        String stale = accountsPage(session);
        assertFalse(stale.contains("name=\"clientSecret\""), "a stale session is not offered the secret form");
        assertTrue(stale.contains("/ui/security/step-up?returnTo=" + encode("/ui/accounts")), stale);
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void afterStepUpTheBrowserLandsOnTheConfirmationPageAndTheActionGoesThrough() {
        UUID publication = scheduledPublication();
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication)
                .queryParam("action", "approve")
                .queryParam("version", version(publication))
                .when().get("/ui/publication/confirm")
                .then().statusCode(200)
                .body(not(containsString("needs your second factor")));

        waitPastStepUpWindow();
        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication)
                .queryParam("action", "approve")
                .queryParam("version", version(publication))
                .when().get("/ui/publication/confirm")
                .then().statusCode(200)
                .body(containsString("needs your second factor"));

        String confirmPath = "/ui/publication/confirm?id=" + publication + "&action=approve&version="
                + version(publication);
        ExtractableResponse<Response> refused = postAction(session, publication, "approve");
        assertStepUpRedirect(refused, confirmPath);
        assertEquals(PublicationStatus.SCHEDULED, status(publication));

        ExtractableResponse<Response> verified = WebStepUpSupport.verifyStepUp(session, enrolment, confirmPath);
        assertEquals(303, verified.statusCode());
        assertEquals(confirmPath, WebStepUpSupport.pathAndQuery(verified.header("Location")));
        String refreshed = verified.cookie(SESSION_COOKIE);

        ExtractableResponse<Response> approved = postAction(refreshed, publication, "approve");
        assertEquals(303, approved.statusCode());
        assertTrue(approved.header("Location").contains(PUBLICATION_PAGE + publication));
        assertEquals(PublicationStatus.APPROVED, status(publication));
    }

    @Test
    void stepUpPageOnlyCarriesReturnTargetsThatAreLocalToTheUi() {
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        WebStepUpSupport.assertStepUpPageCarriesOnlyLocalTargets(session);
    }

    private static void assertStepUpRedirect(ExtractableResponse<Response> response, String returnTo) {
        assertEquals(303, response.statusCode());
        assertEquals(STEP_UP_PREFIX + encode(returnTo), WebStepUpSupport.pathAndQuery(response.header("Location")));
    }

    private ExtractableResponse<Response> postAction(String session, UUID id, String action) {
        String csrf = csrfFrom(session, PUBLICATION_PAGE + id);
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", id.toString())
                .formParam("action", action)
                .formParam("version", version(id))
                .when().post("/ui/publication")
                .then()
                .extract();
    }

    private long version(UUID id) {
        return publications.findByIdAcrossOwners(id).orElseThrow().version();
    }

    private ExtractableResponse<Response> bulkApprove(String session, UUID id) {
        String csrf = csrfFrom(session, "/ui/publications");
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", id.toString())
                .formParam("reviewed", id + ":" + version(id))
                .when().post("/ui/publications/bulk-approve")
                .then()
                .extract();
    }

    private static String accountsPage(String session) {
        return given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts")
                .then().statusCode(200)
                .extract().asString();
    }

    private static ExtractableResponse<Response> connect(String session) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts/connect/X")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> runImport(String session, String kit) {
        String csrf = csrfFrom(session, "/ui/import");
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("path", kit)
                .formParam("startDate", "2032-01-01")
                .when().post("/ui/import/run")
                .then()
                .extract();
    }

    private static String writeKit() throws IOException {
        String slug = "web-step-up-kit-" + UUID.randomUUID().toString().substring(0, 8);
        Path root = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class));
        Path folder = Files.createDirectories(root.resolve(slug));
        Files.writeString(folder.resolve("ahem.json"), """
                {
                  "series": { "slug": "%s", "title": "Step-up kit", "timezone": "America/Sao_Paulo" },
                  "accounts": {}
                }
                """.formatted(slug));
        return slug;
    }

    private UUID scheduledPublication() {
        return scheduled().id();
    }

    private UUID failedPublication() {
        Instant now = Instant.now();
        Publication failed = scheduled()
                .transitionTo(PublicationStatus.APPROVED, now)
                .transitionTo(PublicationStatus.PUBLISHING, now)
                .transitionTo(PublicationStatus.FAILED, now);
        return publications.save(failed).id();
    }

    private Publication scheduled() {
        String slug = "web-step-up-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@step",
                "Step-up", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Step-up series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        LocalDate day = LocalDate.of(2031, 1, 1).plusDays(DAY_OFFSET.incrementAndGet());
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Step-up headline", day));
        Instant slot = day.atTime(12, 0).atZone(series.timezone()).toInstant();
        Publication draft = Publication.draft(UUID.randomUUID(), Owners.admin(), post.id(), account, PublicationFormat.X_THREAD,
                false, List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Step-up body")), now);
        return publications.save(draft.scheduledFor(slot, now).transitionTo(PublicationStatus.SCHEDULED, now));
    }

    private PublicationStatus status(UUID id) {
        return publications.findByIdAcrossOwners(id).orElseThrow().status();
    }
}
