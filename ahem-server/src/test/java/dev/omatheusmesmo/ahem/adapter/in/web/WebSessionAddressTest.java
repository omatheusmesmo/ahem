package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedIn;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedOut;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
@TestProfile(WebSessionAddressTestProfile.class)
class WebSessionAddressTest {

    private static final String OTHER_ADDRESS = "203.0.113.77";
    private static final Pattern ROW_ACTION = Pattern.compile("/ui/security/sessions/([0-9a-f-]{36})/sign-out");

    @Test
    void anotherAddressBrowsesButHasToStepUpBeforeASensitiveActionAndSoDoesTheFirstOneAfterwards() {
        WebStepUpSupport.Enrolment enrolment = WebStepUpSupport.enrolOnce();
        String target = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        String targetId = idOfCurrent(target);
        String csrf = TestUsers.csrfOf(session, "/ui/security");

        given().redirects().follow(false)
                .header("X-Forwarded-For", OTHER_ADDRESS)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/security")
                .then().statusCode(200);

        assertStepUp(revoke(session, csrf, targetId, OTHER_ADDRESS));
        assertStepUp(revoke(session, csrf, targetId, null));
        assertSignedIn(target);

        long step = Math.max(TotpCodec.timeStep(Instant.now()), enrolment.enrolledStep() + 1);
        given().redirects().follow(false)
                .header("X-Forwarded-For", OTHER_ADDRESS)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("returnTo", "/ui/security")
                .formParam("code", TotpCodec.generateCodeForStep(enrolment.secret(), step, TotpCodec.DIGITS))
                .when().post("/ui/security/step-up")
                .then().statusCode(303);

        ExtractableResponse<Response> revoked = revoke(session, csrf, targetId, OTHER_ADDRESS);
        assertEquals(303, revoked.statusCode());
        assertTrue(revoked.header("Location").contains("flash="), revoked.header("Location"));
        assertSignedOut(target);

        String restId = ApiKeys.asAdmin().when().get("/api/v1/admin/sessions")
                .then().statusCode(200)
                .extract().jsonPath().getString("[0].id");
        ApiKeys.asAdmin().when().delete("/api/v1/admin/sessions/" + restId).then().statusCode(403);
    }

    private static String idOfCurrent(String session) {
        String html = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/security")
                .then().statusCode(200)
                .extract().asString();
        for (String row : html.split("<tr>")) {
            Matcher action = ROW_ACTION.matcher(row);
            if (row.contains("(this session)") && action.find()) {
                return action.group(1);
            }
        }
        throw new AssertionError("The current session is not listed");
    }

    private static ExtractableResponse<Response> revoke(String session, String csrf, String id, String address) {
        RequestSpecification request = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf);
        if (address != null) {
            request.header("X-Forwarded-For", address);
        }
        return request.when().post("/ui/security/sessions/" + id + "/sign-out").then().extract();
    }

    private static void assertStepUp(ExtractableResponse<Response> response) {
        assertEquals(303, response.statusCode());
        assertTrue(response.header("Location").contains("/ui/security/step-up"), response.header("Location"));
    }
}
