package io.github.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PathPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = { "/q/health/live", "/q/health/ready", "/q/health" })
    void healthIsPublic(String path) {
        given().when().get(path).then().statusCode(200);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/api/v1/info", "/mcp/anything", "/q/openapi", "/q/metrics", "/anything-else", "/" })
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
    @ValueSource(strings = { "/anything-else", "/q/metrics", "/" })
    void pathOutsideThePolicyIsDeniedEvenToAnAdminKey(String path) {
        ApiKeys.asAdmin().redirects().follow(false)
                .when().get(path)
                .then()
                .statusCode(403);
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
