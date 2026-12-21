package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RequestBodyLimitTest {

    private static final int ONE_MEGABYTE = 1024 * 1024;

    @TestHTTPResource("/oauth/register")
    URL registerUrl;

    @Test
    void oversizedJsonBodyWithContentLengthIsRefusedWithProblemJson() {
        given()
                .contentType("application/json")
                .body("{\"client_name\":\"" + "x".repeat(ONE_MEGABYTE + 1) + "\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(413)
                .contentType("application/problem+json")
                .body("type", equalTo("about:blank"))
                .body("title", equalTo("Payload Too Large"))
                .body("status", equalTo(413))
                .body("detail", containsString("POST /api/v1/media"))
                .body("instance", equalTo("/oauth/register"));
    }

    @Test
    void chunkedBodyWithoutContentLengthIsRefusedBeforeItIsRead() throws IOException, InterruptedException {
        byte[] body = "{\"redirect_uris\":[\"https://example.test/callback\"]}".getBytes(StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(registerUrl.toString()))
                .version(HttpClient.Version.HTTP_1_1)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request,
                HttpResponse.BodyHandlers.ofString());

        assertEquals(413, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"));
        assertTrue(response.body().contains("chunked"), response.body());
    }

    @Test
    void mediaUploadAboveTheSmallLimitIsStillAcceptedAndStored() {
        byte[] pdf = MediaFixtures.pdf();
        byte[] large = new byte[2 * ONE_MEGABYTE];
        ThreadLocalRandom.current().nextBytes(large);
        System.arraycopy(pdf, 0, large, 0, pdf.length);

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "large-" + UUID.randomUUID() + ".pdf", large, "application/pdf")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .body("contentType", equalTo("application/pdf"))
                .body("sizeBytes", equalTo(large.length));
    }
}
