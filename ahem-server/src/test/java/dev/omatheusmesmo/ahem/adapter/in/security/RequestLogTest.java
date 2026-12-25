package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.JsonLog;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;

@QuarkusTest
@TestProfile(RequestLogTest.JsonLogBehindProxy.class)
class RequestLogTest {

    private static final JsonLog LOG = new JsonLog("requests");
    private static final String REQUEST_ID = "X-Request-Id";

    @Test
    void requestWithoutAnIdGetsOneThatIsReturnedAndLogged() {
        String requestId = ApiKeys.asAdmin()
                .when().get("/api/v1/info?note=not-for-the-log")
                .then().statusCode(200)
                .extract().header(REQUEST_ID);

        assertDoesNotThrow(() -> UUID.fromString(requestId));
        JsonPath line = LOG.await("request.completed", "requestId", requestId);
        assertEquals("ahem.access", line.getString("loggerName"));
        assertEquals("INFO", line.getString("level"));
        assertDoesNotThrow(() -> OffsetDateTime.parse(line.getString("timestamp")));
        assertEquals("GET", line.getString("mdc.method"));
        assertEquals("/api/v1/info", line.getString("mdc.path"));
        assertEquals("200", line.getString("mdc.status"));
        assertTrue(line.getString("mdc.credential").startsWith("api-key:"));
        assertNotNull(line.getString("mdc.userId"));
        assertNotNull(line.getString("mdc.durationMs"));
        assertFalse(LOG.text().contains("not-for-the-log"));
    }

    @Test
    void idFromATrustedProxyIsOnEveryLineOfTheRequest() {
        String requestId = "edge-" + UUID.randomUUID();

        ApiKeys.asAdmin()
                .header(REQUEST_ID, requestId)
                .contentType("application/json")
                .body(Map.of("name", "request-log-" + UUID.randomUUID(), "roles", new String[] { "reader" }))
                .when().post("/api/v1/api-keys")
                .then().statusCode(201)
                .header(REQUEST_ID, equalTo(requestId));

        LOG.await("request.completed", "requestId", requestId);
        JsonPath audit = LOG.await("the audit event of the request", line -> "ahem.audit".equals(line.getString("loggerName"))
                && requestId.equals(line.getString("mdc.requestId")));
        assertEquals("API_KEY_CREATED", audit.getString("mdc.action"));
        assertNotNull(audit.getString("mdc.userId"));
    }

    @Test
    void idThatCouldForgeOrFloodTheLogIsReplaced() {
        for (String refused : new String[] { "two words", "a\"quote", "x".repeat(65) }) {
            String requestId = given()
                    .header(REQUEST_ID, refused)
                    .when().get("/ui/login")
                    .then().statusCode(200)
                    .extract().header(REQUEST_ID);
            assertDoesNotThrow(() -> UUID.fromString(requestId));
        }
    }

    @Test
    void errorIdOfARefusalIsTheRequestIdOfTheTrustedProxy() {
        String requestId = "8f2c1a9e0b7d4c55-GRU." + UUID.randomUUID();

        ApiKeys.asAdmin()
                .header(REQUEST_ID, requestId)
                .when().get("/api/v1/publications/" + UUID.randomUUID())
                .then().statusCode(404)
                .header(REQUEST_ID, equalTo(requestId))
                .body("errorId", equalTo(requestId))
                .body("$", not(hasKey("requestId")));

        JsonPath problem = LOG.await("request.problem", "requestId", requestId);
        assertEquals("404", problem.getString("mdc.status"));
        assertNotNull(problem.getString("mdc.reason"));
        LOG.await("request.completed", "requestId", requestId);
    }

    @Test
    void requestRefusedBeforeRoutingHasItsIdInTheBodyAndInTheLog() {
        String requestId = "early-" + UUID.randomUUID();

        given()
                .header(REQUEST_ID, requestId)
                .contentType("application/json")
                .body("x".repeat(1024 * 1024 + 1))
                .when().post("/api/v1/publications")
                .then().statusCode(413)
                .header(REQUEST_ID, equalTo(requestId))
                .body("errorId", equalTo(requestId));

        assertEquals("413", LOG.await("request.problem", "requestId", requestId).getString("mdc.status"));
        assertEquals("413", LOG.await("request.completed", "requestId", requestId).getString("mdc.status"));
    }

    @Test
    void errorPageOfTheWebUiShowsTheIdOfTheTrustedProxy() {
        String requestId = "page-" + UUID.randomUUID();

        given()
                .header(REQUEST_ID, requestId)
                .queryParam("token", "no-such-token")
                .when().get("/ui/invitation")
                .then().statusCode(404)
                .body(containsString("errorId: <code>" + requestId + "</code>"));

        LOG.await("request.problem", "requestId", requestId);
    }

    @Test
    void tokensInTheAddressNeverReachTheLog() {
        String mediaToken = "media-" + UUID.randomUUID();
        String code = "code-" + UUID.randomUUID();
        String state = "state-" + UUID.randomUUID();
        String invitation = "invitation-" + UUID.randomUUID();

        String media = given().when().get("/public/media/" + mediaToken + "/photo.jpg")
                .then().statusCode(404).extract().header(REQUEST_ID);
        String ticket = "ticket-" + UUID.randomUUID();
        String upload = given().when().put("/public/uploads/" + ticket)
                .then().statusCode(404).extract().header(REQUEST_ID);
        String callback = given().redirects().follow(false)
                .queryParam("code", code).queryParam("state", state)
                .when().get("/oauth/callback/x")
                .then().extract().header(REQUEST_ID);
        String page = given().redirects().follow(false)
                .queryParam("token", invitation)
                .when().get("/ui/invitation")
                .then().extract().header(REQUEST_ID);

        for (String event : new String[] { "request.problem", "request.completed" }) {
            assertEquals("/public/media/[redacted]/photo.jpg",
                    LOG.await(event, "requestId", media).getString("mdc.path"));
        }
        for (String event : new String[] { "request.problem", "request.completed" }) {
            assertEquals("/public/uploads/[redacted]",
                    LOG.await(event, "requestId", upload).getString("mdc.path"));
        }
        LOG.await("request.completed", "requestId", callback);
        LOG.await("request.completed", "requestId", page);
        String log = LOG.text();
        for (String secret : new String[] { mediaToken, ticket, code, state, invitation }) {
            assertFalse(log.contains(secret), "The log holds " + secret);
        }
    }

    public static class JsonLogBehindProxy extends ProxyForwardingTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
            overrides.putAll(LOG.configuration());
            return overrides;
        }
    }
}
