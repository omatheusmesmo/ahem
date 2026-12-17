package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class ApiKeyResourceTest {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final int PAGES_TO_SEARCH = 1000;

    @Test
    void requestWithoutAKeyGetsA401Problem() {
        given()
                .when().get("/api/v1/api-keys")
                .then()
                .statusCode(401)
                .contentType(PROBLEM_JSON)
                .header("WWW-Authenticate", startsWith("Bearer"))
                .body("type", equalTo("about:blank"))
                .body("title", equalTo("Unauthorized"))
                .body("status", equalTo(401))
                .body("instance", equalTo("/api/v1/api-keys"));
    }

    @Test
    void unknownKeyGetsA401ProblemThatDoesNotEchoIt() {
        String unknown = "ahm_this-key-was-never-issued-0000000000000000";

        ApiKeys.withKey(unknown)
                .when().get("/api/v1/info")
                .then()
                .statusCode(401)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(401))
                .body(not(containsString(unknown)));
    }

    @Test
    void bootstrapKeyIsAnAdminKey() {
        Map<String, Object> bootstrap = listedKeyNamed("bootstrap");

        assertEquals(List.of("admin"), bootstrap.get("roles"));
        assertEquals("ahm_test-onl", bootstrap.get("prefix"));
    }

    /**
     * Goes through the pages, because the database may hold the keys of earlier runs and the list
     * starts with the newest.
     */
    private static Map<String, Object> listedKeyNamed(String name) {
        for (int page = 0; page < PAGES_TO_SEARCH; page++) {
            List<Map<String, Object>> keys = ApiKeys.asAdmin()
                    .when().get("/api/v1/api-keys?size=100&page=" + page)
                    .then().statusCode(200)
                    .extract().jsonPath().getList("$");
            if (keys.isEmpty()) {
                break;
            }
            for (Map<String, Object> key : keys) {
                if (name.equals(key.get("name"))) {
                    return key;
                }
            }
        }
        throw new AssertionError("No API key named " + name + " is listed");
    }

    @Test
    void createdKeyIsShownOnceThenAuthenticatesUntilItIsRevoked() {
        ExtractableResponse<Response> created = ApiKeys.create("editor");
        String id = created.path("id");
        String key = created.path("key");

        created.response().then()
                .header("Location", containsString("/api/v1/api-keys/" + id))
                .body("key", matchesPattern("ahm_[A-Za-z0-9_-]{43}"))
                .body("prefix", equalTo(key.substring(0, 12)))
                .body("roles", equalTo(List.of("editor")))
                .body("createdAt", notNullValue());

        ApiKeys.withKey(key).when().get("/api/v1/info").then().statusCode(200);

        ApiKeys.asAdmin()
                .when().get("/api/v1/api-keys?size=100")
                .then()
                .statusCode(200)
                .body("id", hasItem(id))
                .body("find { it.id == '" + id + "' }.key", nullValue())
                .body("find { it.id == '" + id + "' }.lastUsedAt", notNullValue())
                .body("find { it.id == '" + id + "' }.revokedAt", nullValue())
                .body(not(containsString(key)));

        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + id).then().statusCode(204);

        ApiKeys.withKey(key)
                .when().get("/api/v1/info")
                .then()
                .statusCode(401)
                .contentType(PROBLEM_JSON);
        ApiKeys.asAdmin()
                .when().get("/api/v1/api-keys?size=100")
                .then()
                .body("find { it.id == '" + id + "' }.revokedAt", notNullValue());
    }

    @Test
    void revokingTwiceIsHarmlessAndAnUnknownIdIsA404Problem() {
        String id = ApiKeys.create("reader").path("id");

        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + id).then().statusCode(204);
        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + id).then().statusCode(204);

        ApiKeys.asAdmin()
                .when().delete("/api/v1/api-keys/" + UUID.randomUUID())
                .then()
                .statusCode(404)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(404));
    }

    @Test
    void readerKeyCallingAnAdminOperationGetsA403Problem() {
        String reader = ApiKeys.secretWith("reader");

        ApiKeys.withKey(reader)
                .when().get("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .contentType(PROBLEM_JSON)
                .body("type", equalTo("about:blank"))
                .body("title", equalTo("Forbidden"))
                .body("status", equalTo(403))
                .body("instance", equalTo("/api/v1/api-keys"));
    }

    @Test
    void invalidRequestListsEachViolationWithItsFieldPath() {
        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("name", " ", "roles", List.of("root")))
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(400))
                .body("violations.size()", equalTo(2))
                .body("violations.field", hasItems(equalTo("name"), startsWith("roles")))
                .body("violations.in", hasItems("body"))
                .body("violations.find { it.field == 'name' }.message", notNullValue());
    }

    @Test
    void pageSizeAboveTheLimitIsAValidationProblem() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/api-keys?size=101")
                .then()
                .statusCode(400)
                .contentType(PROBLEM_JSON)
                .body("violations.field", hasItem("size"))
                .body("violations.in", hasItem("query"));
    }
}
