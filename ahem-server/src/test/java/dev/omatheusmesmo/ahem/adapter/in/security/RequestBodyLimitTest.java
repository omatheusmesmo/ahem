package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;

@QuarkusTest
class RequestBodyLimitTest {

    private static final Pattern CONTENT_LENGTH = Pattern.compile("(?i)content-length: (\\d+)");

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
    void refusalCarriesAnEncodedQuoteBackslashAndControlCharacterAsValidJson() throws IOException {
        String path = "/oauth/a%22b%5Cc%01d";

        String response;
        try (Socket socket = send(path)) {
            response = readResponse(socket);
        }

        assertTrue(response.startsWith("HTTP/1.1 413"), response);
        assertTrue(response.toLowerCase(Locale.ROOT).contains("content-type: application/problem+json"), response);
        String body = response.substring(response.indexOf("\r\n\r\n") + 4);
        assertEquals(path, new JsonPath(body).getString("instance"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/oauth/a\"b", "/oauth/a\\b", "/oauth/a\u0001b" })
    void rawQuoteBackslashOrControlCharacterIsRefusedBeforeAnyBodyIsBuilt(String path) throws IOException {
        try (Socket socket = send(path)) {
            String statusLine = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();

            assertTrue(statusLine.contains(" 400 "), statusLine);
        }
    }

    private static String readResponse(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            assertTrue(next >= 0, "the server closed the connection inside the headers: " + head);
            head.append((char) next);
        }
        Matcher length = CONTENT_LENGTH.matcher(head);
        assertTrue(length.find(), head.toString());
        return head + new String(in.readNBytes(Integer.parseInt(length.group(1))), StandardCharsets.UTF_8);
    }

    private Socket send(String path) throws IOException {
        String head = "POST " + path + " HTTP/1.1\r\nHost: " + registerUrl.getAuthority()
                + "\r\nContent-Type: application/json\r\nContent-Length: " + (2 * ONE_MEGABYTE)
                + "\r\nConnection: close\r\n\r\n";
        Socket socket = new Socket(registerUrl.getHost(), registerUrl.getPort());
        socket.setSoTimeout(10_000);
        socket.getOutputStream().write(head.getBytes(StandardCharsets.ISO_8859_1));
        socket.getOutputStream().flush();
        return socket;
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
