package dev.omatheusmesmo.ahem.support;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/** The requests of a device sign-in: the client side ones and the ones of the person on the verification page. */
public final class DeviceSignIns {

    private static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:device_code";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    private DeviceSignIns() {
    }

    public record DeviceSignIn(String clientId, String deviceCode, String userCode) {

        public Response poll() {
            return DeviceSignIns.poll(clientId, deviceCode);
        }
    }

    /** Signs the bootstrap administrator in, as the client behind the given forwarded address. */
    public static String adminSession(String forwardedFor) {
        return given().redirects().follow(false)
                .header("X-Forwarded-For", forwardedFor)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(TestUsers.SESSION_COOKIE);
    }

    public static Response request(String clientId, String scope) {
        return given()
                .formParam("client_id", clientId)
                .formParam("scope", scope)
                .when().post("/oauth/device_authorization");
    }

    public static DeviceSignIn start(String scope) {
        String clientId = TestUsers.registerClient();
        ExtractableResponse<Response> issued = request(clientId, scope).then().statusCode(200).extract();
        return new DeviceSignIn(clientId, issued.path("device_code"), issued.path("user_code"));
    }

    public static Response poll(String clientId, String deviceCode) {
        return given()
                .formParam("grant_type", GRANT_TYPE)
                .formParam("client_id", clientId)
                .formParam("device_code", deviceCode)
                .when().post("/oauth/token");
    }

    public static String csrf(String session) {
        String html = given().cookie(TestUsers.SESSION_COOKIE, session)
                .when().get("/ui/device")
                .then().statusCode(200)
                .extract().asString();
        Matcher matcher = CSRF_PATTERN.matcher(html);
        assertTrue(matcher.find(), "the code form carries a CSRF token");
        return matcher.group(1);
    }

    public static Response lookUp(String session, String userCode) {
        return given().redirects().follow(false)
                .cookie(TestUsers.SESSION_COOKIE, session)
                .formParam("csrf-token", csrf(session))
                .formParam("code", userCode)
                .when().post("/ui/device");
    }

    public static Response decide(String session, String userCode, String decision, String role) {
        return given().redirects().follow(false)
                .cookie(TestUsers.SESSION_COOKIE, session)
                .formParam("csrf-token", csrf(session))
                .formParam("code", userCode)
                .formParam("decision", decision)
                .formParam("role", role)
                .when().post("/ui/device/decision");
    }
}
