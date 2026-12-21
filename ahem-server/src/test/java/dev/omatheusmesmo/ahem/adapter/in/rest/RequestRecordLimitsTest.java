package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.KitMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RequestRecordLimitsTest {

    @Inject
    Validator validator;

    @Test
    void oversizedKitMediaPathIsRejectedAndTheBoundaryIsAccepted() {
        assertFalse(validator.validate(new KitMediaRequest("a".repeat(64), "b".repeat(1024), "c".repeat(255)))
                .stream().anyMatch(violation -> violation.getPropertyPath().toString().equals("relativePath")));
        assertViolation(new KitMediaRequest("a".repeat(64), "b".repeat(1025), "c".repeat(255)), "relativePath");
        assertViolation(new KitMediaRequest("a".repeat(64), "b".repeat(10), "c".repeat(256)), "fileName");
    }

    @Test
    void listOfPublicationItemsIsCappedAtFifty() {
        assertTrue(validator.validate(publicationWithItems(50)).isEmpty());
        assertViolation(publicationWithItems(51), "items");
    }

    @Test
    void mediaAttachmentsPerItemAreCappedAtTwenty() {
        List<PublicationMediaRequest> media = IntStream.range(0, 21)
                .mapToObj(index -> new PublicationMediaRequest(UUID.randomUUID(), index, "image"))
                .toList();
        PublicationItemRequest item = new PublicationItemRequest(0, null, "text", media);
        Set<ConstraintViolation<PublicationItemRequest>> violations = validator.validate(item);
        assertEquals(1, violations.size(), violations.toString());
        assertEquals("media", violations.iterator().next().getPropertyPath().toString());
    }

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

    private <T> void assertViolation(T record, String property) {
        Set<ConstraintViolation<T>> violations = validator.validate(record);
        assertTrue(violations.stream().anyMatch(violation -> violation.getPropertyPath().toString().equals(property)),
                "Expected a violation on " + property + " but got " + violations);
    }

    private static PublicationCreateRequest publicationWithItems(int count) {
        List<PublicationItemRequest> items = IntStream.range(0, count)
                .mapToObj(index -> new PublicationItemRequest(index, null, "text", List.of()))
                .toList();
        return new PublicationCreateRequest(null, UUID.randomUUID(), "image", null, false, false, items);
    }
}
