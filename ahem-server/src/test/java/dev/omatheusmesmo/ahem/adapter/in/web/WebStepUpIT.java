package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.csrfFrom;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.encode;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.waitPastStepUpWindow;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * Packaged-application counterpart of {@link WebStepUpTest}. It cannot inject repositories, so it uses
 * no fixtures: the guard runs before any service lookup, so the stale requests name publications that
 * do not exist and still prove that nothing is reached.
 */
@QuarkusIntegrationTest
@QuarkusTestResource(OAuthTestResource.class)
@TestProfile(WebStepUpIntegrationTestProfile.class)
class WebStepUpIT {

    private static WebStepUpSupport.Enrolment enrolment;

    @BeforeEach
    void enrolAdminOnce() {
        enrolment = WebStepUpSupport.enrolOnce();
    }

    @Test
    void staleStepUpRedirectsEveryOutwardActionAndTheFreshOneConnects() {
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        waitPastStepUpWindow();

        UUID publication = UUID.randomUUID();
        assertStepUpRedirect(postPublicationAction(session, publication, "approve"),
                "/ui/publication/confirm?id=" + publication + "&action=approve");
        assertStepUpRedirect(postPublicationAction(session, publication, "publish_now"),
                "/ui/publication/confirm?id=" + publication + "&action=publish_now");
        assertStepUpRedirect(postPublicationAction(session, publication, "retry"),
                "/ui/publication/confirm?id=" + publication + "&action=retry");
        assertStepUpRedirect(postSchedule(session, publication),
                "/ui/publication?id=" + publication + "&localDateTime=" + encode("2031-03-04T09:00"));
        assertStepUpRedirect(postBulkApprove(session, publication), "/ui/publications/bulk-confirm?id=" + publication);
        assertStepUpRedirect(postKitImport(session), "/ui/import");
        assertStepUpRedirect(connect(session), "/ui/accounts/connect/X");

        ExtractableResponse<Response> verified = WebStepUpSupport.verifyStepUp(session, enrolment,
                "/ui/accounts/connect/X");
        assertEquals(303, verified.statusCode());
        String refreshed = verified.cookie(SESSION_COOKIE);

        ExtractableResponse<Response> started = connect(refreshed);
        assertEquals(303, started.statusCode());
        assertTrue(started.header("Location").contains("authorize"));
    }

    @Test
    void stepUpPageOnlyCarriesReturnTargetsThatAreLocalToTheUi() {
        WebStepUpSupport.assertStepUpPageCarriesOnlyLocalTargets(WebStepUpSupport.loginWithRecoveryCode(enrolment));
    }

    private static void assertStepUpRedirect(ExtractableResponse<Response> response, String returnTo) {
        assertEquals(303, response.statusCode());
        assertEquals("/ui/security/step-up?returnTo=" + encode(returnTo),
                WebStepUpSupport.pathAndQuery(response.header("Location")));
    }

    private static ExtractableResponse<Response> postPublicationAction(String session, UUID id, String action) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/publications"))
                .formParam("id", id.toString())
                .formParam("action", action)
                .when().post("/ui/publication")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> postSchedule(String session, UUID id) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/publications"))
                .formParam("id", id.toString())
                .formParam("localDateTime", "2031-03-04T09:00")
                .when().post("/ui/publication/schedule")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> postBulkApprove(String session, UUID id) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/publications"))
                .formParam("id", id.toString())
                .when().post("/ui/publications/bulk-approve")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> postKitImport(String session) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfFrom(session, "/ui/import"))
                .formParam("path", "web-step-up-missing-kit")
                .formParam("startDate", "2032-01-01")
                .when().post("/ui/import/run")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> connect(String session) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts/connect/X")
                .then()
                .extract();
    }
}
