package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;

@QuarkusTest
class RequestGuardProblemTest {

    @Inject
    RequestGuardFilter guard;

    @Test
    void problemBodyEscapesControlCharactersThatHttpItselfWouldRefuse() {
        String path = "/a\"b\\c\u0001\nd";

        String body = guard.problemJson(new RequestBodyLimit.Refusal(413, "Payload Too Large", "big"), path);

        assertTrue(body.chars().noneMatch(character -> character < ' '), "unescaped control character in " + body);
        assertEquals(path, new JsonPath(body).getString("instance"));
    }
}
