package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Stream;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.media.PublicMediaToken;
import dev.omatheusmesmo.ahem.application.media.UploadTicket;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.config.EncoderConfig;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
class MediaUploadTicketTest {

    private static final String TICKETS = "/api/v1/media/upload-tickets";
    private static final String PROBLEM = "application/problem+json";
    private static final int ABOVE_THE_BODY_CAP = 3 * 1024 * 1024;

    @Test
    void anEditorUploadsAFileLargerThanTheBodyCapAndOwnsTheAsset() {
        String key = ApiKeys.secretWith("editor");
        byte[] png = png(ABOVE_THE_BODY_CAP);
        ExtractableResponse<Response> ticket = ticket(ApiKeys.withKey(key), "big.png", png);
        assertFalse(ticket.jsonPath().getBoolean("alreadyStored"));
        assertEquals("PUT", ticket.path("method"));
        Instant expiresAt = Instant.parse(ticket.path("expiresAt"));
        assertTrue(expiresAt.isAfter(Instant.now().plus(10, ChronoUnit.MINUTES)));
        assertTrue(expiresAt.isBefore(Instant.now().plus(16, ChronoUnit.MINUTES)));

        ExtractableResponse<Response> stored = put(pathOf(ticket), png)
                .then()
                .statusCode(201)
                .header("Cache-Control", equalTo("private, no-store"))
                .header("Location", notNullValue())
                .body("sha256", equalTo(sha256(png)))
                .body("sizeBytes", equalTo(png.length))
                .body("originalFilename", equalTo("big.png"))
                .extract();

        ApiKeys.withKey(key)
                .when().get("/api/v1/media/" + stored.path("id"))
                .then().statusCode(200)
                .body("sha256", equalTo(sha256(png)));
        ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .body("action", hasItem("MEDIA_UPLOAD_TICKET_ISSUED"))
                .body("target", hasItem("sha256=" + sha256(png) + " size=" + png.length));
        assertNoSpoolLeft();
    }

    @Test
    void sendingATicketTwiceStoresNothingNewAndTheNextRequestSaysItIsStored() {
        String key = ApiKeys.secretWith("editor");
        byte[] png = png(16);
        String path = pathOf(ticket(ApiKeys.withKey(key), "twice.png", png));
        String id = put(path, png).then().statusCode(201).extract().path("id");

        put(path, png).then().statusCode(200).body("id", equalTo(id));

        ApiKeys.withKey(key)
                .contentType("application/json")
                .body(request("twice.png", png.length, sha256(png)))
                .when().post(TICKETS)
                .then().statusCode(200)
                .body("alreadyStored", equalTo(true))
                .body("asset.id", equalTo(id))
                .body("uploadUrl", nullValue())
                .body("expiresAt", nullValue());
    }

    @Test
    void theContentTypeThatCurlSendsByDefaultIsAccepted() {
        byte[] png = png(16);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "form.png", png));

        given().config(RestAssured.config().encoderConfig(EncoderConfig.encoderConfig()
                .encodeContentTypeAs("application/x-www-form-urlencoded", ContentType.BINARY)))
                .contentType("application/x-www-form-urlencoded").body(png)
                .when().put(path)
                .then().statusCode(201)
                .body("sha256", equalTo(sha256(png)));
    }

    @Test
    void otherBytesOfTheRightLengthAreRefusedAndNothingIsStored() {
        String key = ApiKeys.secretWith("editor");
        byte[] png = png(64);
        byte[] other = png(64);
        String path = pathOf(ticket(ApiKeys.withKey(key), "wrong.png", png));

        assertRefused(put(path, other), 422, path);

        assertNotStored(key, other);
        assertNotStored(key, png);
        assertNoSpoolLeft();
    }

    @Test
    void aShorterBodyWithoutALengthIsRefused() {
        byte[] png = png(64);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "short.png", png));

        HttpResponse<String> refused = putChunked(path, Arrays.copyOf(png, png.length - 1));

        assertEquals(422, refused.statusCode(), refused.body());
        assertNoSpoolLeft();
    }

    @Test
    void aBodyLongerThanTheTicketIsRefused() {
        byte[] png = png(64);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "long.png", png));

        HttpResponse<String> refused = putChunked(path, Arrays.copyOf(png, png.length + 1));

        assertEquals(413, refused.statusCode(), refused.body());
        assertTrue(refused.body().contains("urn:ahem:problem:upload-too-large"), refused.body());
        assertFalse(refused.body().contains(ticketOf(path)), refused.body());
        assertNoSpoolLeft();
    }

    @Test
    void aDeclaredLengthThatDiffersFromTheTicketIsRefused() {
        byte[] png = png(64);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "length.png", png));

        assertRefused(put(path, Arrays.copyOf(png, png.length + 1)), 400, path);
        assertRefused(put(path, Arrays.copyOf(png, png.length - 1)), 400, path);
    }

    @Test
    void aFileThatIsNotMediaIsRefusedWithoutEchoingTheTicket() {
        byte[] text = ("plain text " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "note.png", text));

        assertRefused(put(path, text), 415, path);
        assertNoSpoolLeft();
    }

    @Test
    void expiredTamperedAndForeignTokensAreNotFound() {
        byte[] png = png(16);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "gone.png", png));
        String expired = "/public/uploads/" + new UploadTicket(Owners.freshAdmin(), sha256(png), png.length,
                Instant.now().minus(1, ChronoUnit.MINUTES), "gone.png")
                .sign(PublicMediaToken.keyBytes(SecurityTestResource.PUBLIC_MEDIA_SIGNING_KEY));
        int mac = path.lastIndexOf('.') + 1;
        String tampered = path.substring(0, mac) + (path.charAt(mac) == 'A' ? 'B' : 'A') + path.substring(mac + 1);
        String mediaToken = "/public/uploads/" + PublicMediaToken.sign(
                SecurityTestResource.PUBLIC_MEDIA_SIGNING_KEY, Owners.freshAdmin(), UUID.randomUUID(), UUID.randomUUID(),
                Instant.now().plus(15, ChronoUnit.MINUTES), null);

        for (String refused : List.of(expired, tampered, mediaToken)) {
            assertRefused(put(refused, png), 404, refused).then()
                    .body("type", equalTo("urn:ahem:problem:media-link-not-found"))
                    .body("detail", nullValue());
        }
        given().when().get("/public/media/" + ticketOf(path) + "/gone.png")
                .then().statusCode(404);
    }

    @Test
    void anOwnerLoweredToReaderCannotRedeemATicket() {
        TestUsers.TestUser user = TestUsers.create("editor");
        String token = user.authorize("editor").accessToken();
        byte[] png = png(24);
        String path = pathOf(ticket(TestUsers.withBearer(token), "lowered.png", png));
        ApiKeys.asAdmin().contentType(ContentType.JSON).body(Map.of("role", "reader"))
                .when().put("/api/v1/admin/users/" + user.id() + "/role-ceiling").then().statusCode(200);

        assertRefused(put(path, png), 404, path);
    }

    @Test
    void aDisabledOwnerCannotRedeemATicket() {
        TestUsers.TestUser user = TestUsers.create("editor");
        String token = user.authorize("editor").accessToken();
        byte[] png = png(16);
        String path = pathOf(ticket(TestUsers.withBearer(token), "disabled.png", png));
        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user.id() + "/disable").then().statusCode(200);

        assertRefused(put(path, png), 404, path);
    }

    @Test
    void aLockDownRefusesBothIssuingAndRedeeming() throws SQLException {
        String key = ApiKeys.secretWith("editor");
        byte[] png = png(16);
        String path = pathOf(ticket(ApiKeys.withKey(key), "locked.png", png));
        try {
            ApiKeys.asAdmin().contentType("application/json").body(Map.of("revokeApiKeys", false))
                    .when().post("/api/v1/admin/lockdown")
                    .then().statusCode(200);

            assertRefused(put(path, png), 409, path);
            ApiKeys.withKey(key).contentType("application/json")
                    .body(request("locked.png", png.length, sha256(png)))
                    .when().post(TICKETS)
                    .then().statusCode(409)
                    .body("type", equalTo("urn:ahem:problem:lockdown-active"));
        } finally {
            liftLockdown();
        }
    }

    @Test
    void onlyAnEditorCredentialGetsATicket() {
        Map<String, Object> body = request("role.png", 10, "b".repeat(64));

        ApiKeys.withKey(ApiKeys.secretWith("reader")).contentType("application/json").body(body)
                .when().post(TICKETS)
                .then().statusCode(403);
        given().contentType("application/json").body(body)
                .when().post(TICKETS)
                .then().statusCode(401);
    }

    @Test
    void theUploadPathTakesOnlyPut() {
        byte[] png = png(16);
        String path = pathOf(ticket(ApiKeys.withKey(ApiKeys.secretWith("editor")), "method.png", png));

        given().when().get(path).then().statusCode(405);
        given().contentType("application/octet-stream").body(png).when().post(path).then().statusCode(405);
        given().when().delete(path).then().statusCode(anyOf(equalTo(405), equalTo(403)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            a.png | 10 | ABCDEF
            a.png | 10 | short
            a.png | 0  | cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc
            ' '   | 10 | cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc
            """)
    void aBadRequestIsRefused(String filename, long sizeBytes, String sha256) {
        ApiKeys.withKey(ApiKeys.secretWith("editor")).contentType("application/json")
                .body(request(filename, sizeBytes, sha256))
                .when().post(TICKETS)
                .then().statusCode(400)
                .contentType(PROBLEM)
                .body("type", equalTo("urn:ahem:problem:invalid-request"));
    }

    @Test
    void aFileAboveTheUploadLimitGetsNoTicket() {
        ApiKeys.withKey(ApiKeys.secretWith("editor")).contentType("application/json")
                .body(request("huge.mp4", 3L * 1024 * 1024 * 1024, "d".repeat(64)))
                .when().post(TICKETS)
                .then().statusCode(413)
                .contentType(PROBLEM);
    }

    private static ExtractableResponse<Response> ticket(RequestSpecification credential, String filename,
            byte[] content) {
        return credential.contentType("application/json")
                .body(request(filename, content.length, sha256(content)))
                .when().post(TICKETS)
                .then().statusCode(200)
                .extract();
    }

    private static Map<String, Object> request(String filename, long sizeBytes, String sha256) {
        return Map.of("filename", filename, "sizeBytes", sizeBytes, "sha256", sha256);
    }

    private static String pathOf(ExtractableResponse<Response> ticket) {
        return URI.create(ticket.path("uploadUrl")).getRawPath();
    }

    private static String ticketOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static Response put(String path, byte[] content) {
        return given().contentType("application/octet-stream").body(content)
                .when().put(path);
    }

    private static HttpResponse<String> putChunked(String path, byte[] content) {
        URI server = URI.create(RestAssured.baseURI + ":" + RestAssured.port);
        HttpRequest request = HttpRequest.newBuilder(server.resolve(path))
                .version(HttpClient.Version.HTTP_1_1)
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(content)))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static Response assertRefused(Response response, int status, String path) {
        response.then().statusCode(status).contentType(PROBLEM)
                .body("instance", equalTo("/public/uploads/redacted"));
        assertFalse(response.asString().contains(ticketOf(path)), response.asString());
        return response;
    }

    private static void assertNotStored(String key, byte[] content) {
        ApiKeys.withKey(key).queryParam("sha256", sha256(content))
                .when().get("/api/v1/media")
                .then().statusCode(404);
    }

    private static void assertNoSpoolLeft() {
        Path uploads = SecurityTestResource.mediaRoot().resolve(".uploads");
        try (Stream<Path> files = Files.list(uploads)) {
            assertEquals(List.of(), files.filter(file -> file.getFileName().toString().startsWith("ticket-")).toList());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static byte[] png(int extraBytes) {
        byte[] seed = new byte[Math.max(extraBytes, 36)];
        byte[] random = UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(random, 0, seed, 0, random.length);
        return MediaFixtures.png(64, 64, seed);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    protected String databaseUrl() {
        return ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class);
    }

    private void liftLockdown() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        try (Connection database = new Driver().connect(databaseUrl(), credentials);
                PreparedStatement reset = database.prepareStatement("update lockdown set active = false,"
                        + " entered_at = null, entered_by = null, lifted_at = null, lifted_by = null")) {
            reset.executeUpdate();
        }
    }
}
