package io.github.omatheusmesmo.ahem.support;

import static io.restassured.RestAssured.given;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Creates API keys through the API, the way a real admin would.
 */
public final class ApiKeys {

    private ApiKeys() {
    }

    public static RequestSpecification asAdmin() {
        return withKey(SecurityTestResource.ADMIN_KEY);
    }

    public static RequestSpecification withKey(String key) {
        return given().header("Authorization", "Bearer " + key);
    }

    public static ExtractableResponse<Response> create(String... roles) {
        return asAdmin()
                .contentType("application/json")
                .body(Map.of("name", "test-" + UUID.randomUUID(), "roles", List.of(roles)))
                .when().post("/api/v1/api-keys")
                .then().statusCode(201)
                .extract();
    }

    public static String secretWith(String... roles) {
        return create(roles).path("key");
    }
}
