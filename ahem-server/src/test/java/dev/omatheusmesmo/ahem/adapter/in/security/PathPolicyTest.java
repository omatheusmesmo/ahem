package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PathPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = { "/q/health/live", "/q/health/ready", "/q/health" })
    void healthIsNotAnsweredOnTheApplicationListener(String path) {
        PathPolicyAnswer health = PathPolicyAnswer.anonymous(path);
        assertNotEquals(200, health.status());
        assertEquals(PathPolicyAnswer.anonymous("/anything-else"), health);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/q/health/live", "/q/health/ready", "/q/health" })
    void healthIsDeniedToAnAdminKeyLikeAnyUnknownPath(String path) {
        assertEquals(PathPolicyAnswer.asAdmin("/anything-else"), PathPolicyAnswer.asAdmin(path));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/api/v1/info", "/mcp/anything", "/q/openapi", "/q/metrics", "/anything-else" })
    void everythingElseAsksAnAnonymousCallerForAKeyWithAProblemDocument(String path) {
        given().redirects().follow(false)
                .when().get(path)
                .then()
                .statusCode(401)
                .contentType("application/problem+json")
                .body("status", equalTo(401))
                .body("title", equalTo("Unauthorized"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/anything-else", "/q/metrics", "/mcp", "/mcp/anything" })
    void pathOutsideThePolicyIsDeniedEvenToAnAdminKey(String path) {
        ApiKeys.asAdmin().redirects().follow(false)
                .when().get(path)
                .then()
                .statusCode(403);
    }

    @Test
    void theBareAddressSendsABrowserToTheWebUi() {
        given().redirects().follow(false)
                .when().get("/")
                .then()
                .statusCode(303)
                .header("Location", endsWith("/ui/dashboard"));
    }

    @Test
    void theBareAddressTakesNoWrites() {
        given().redirects().follow(false).contentType("application/json").body("{}")
                .when().post("/")
                .then()
                .statusCode(405);
    }

    @Test
    void openApiDocumentNeedsAKeyAndDeclaresTheBearerScheme() {
        ApiKeys.asAdmin()
                .accept("application/json")
                .when().get("/q/openapi")
                .then()
                .statusCode(200)
                .body("components.securitySchemes.apiKey.type", equalTo("http"))
                .body("components.securitySchemes.apiKey.scheme", equalTo("bearer"))
                .body("paths.'/api/v1/api-keys'.post.responses.'400'", notNullValue());
    }
}
