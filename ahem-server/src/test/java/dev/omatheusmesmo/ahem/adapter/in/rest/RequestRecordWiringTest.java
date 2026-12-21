package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RequestRecordWiringTest {

    @Test
    void registrationRefusesMoreRedirectUrisThanTheCap() {
        String uris = IntStream.range(0, 11)
                .mapToObj(index -> "\"https://client.example.test/callback-" + index + "\"")
                .reduce((first, second) -> first + "," + second)
                .orElseThrow();
        given()
                .contentType("application/json")
                .body("{\"client_name\":\"limits\",\"redirect_uris\":[" + uris + "],"
                        + "\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_redirect_uri"))
                .body("error_description", equalTo("A client may register at most 10 redirect_uris"));
    }

    @Test
    void publicationWithMoreThanFiftyItemsIsRefusedOverHttp() {
        String items = IntStream.range(0, 51)
                .mapToObj(index -> "{\"position\":" + index + ",\"text\":\"item\",\"media\":[]}")
                .reduce((first, second) -> first + "," + second)
                .orElseThrow();
        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType("application/json")
                .body("{\"accountId\":\"" + UUID.randomUUID() + "\",\"format\":\"image\",\"items\":[" + items + "]}")
                .when().post("/api/v1/publications")
                .then()
                .statusCode(400);
    }
}
