package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.media.PublicMediaToken;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.PublicationMediaSeeds;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
class PublicMediaResourceTest {

    @Test
    void validLinkServesBytesAndSupportsHeadAndRange() throws Exception {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        Held held = holdPublishing(png);
        try {
            String path = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                    "slide.png");

            byte[] downloaded = given()
                    .when().get(path)
                    .then()
                    .statusCode(200)
                    .header("Cache-Control", equalTo("private, no-store"))
                    .header("X-Robots-Tag", equalTo("noindex"))
                    .header("Accept-Ranges", equalTo("bytes"))
                    .header("Content-Length", equalTo(String.valueOf(png.length)))
                    .contentType("image/png")
                    .extract().asByteArray();
            assertArrayEquals(png, downloaded);

            byte[] head = given()
                    .when().head(path)
                    .then()
                    .statusCode(200)
                    .header("Cache-Control", equalTo("private, no-store"))
                    .header("X-Robots-Tag", equalTo("noindex"))
                    .header("Content-Length", equalTo(String.valueOf(png.length)))
                    .contentType("image/png")
                    .extract().asByteArray();
            assertArrayEquals(new byte[0], head);

            byte[] partial = given()
                    .header("Range", "bytes=8-23")
                    .when().get(path)
                    .then()
                    .statusCode(206)
                    .header("Content-Range", equalTo("bytes 8-23/" + png.length))
                    .header("Content-Length", equalTo("16"))
                    .header("Cache-Control", equalTo("private, no-store"))
                    .header("X-Robots-Tag", equalTo("noindex"))
                    .extract().asByteArray();
            assertArrayEquals(Arrays.copyOfRange(png, 8, 24), partial);

        } finally {
            held.close();
        }
    }

    @Test
    void everyRangeFormAnswersWithTheExpectedBytesAndHeaders() throws Exception {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        Held held = holdPublishing(png);
        try {
            String path = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                    "slide.png");
            int size = png.length;

            assertWholeFile(path, null, png);
            assertPartial(path, "bytes=8-23", png, 8, 23);
            assertPartial(path, "bytes=8-" + (size + 100), png, 8, size - 1);
            assertPartial(path, "bytes=8-", png, 8, size - 1);
            assertPartial(path, "bytes=-16", png, size - 16, size - 1);
            assertPartial(path, "bytes=" + (size - 1) + "-", png, size - 1, size - 1);

            assertWholeFile(path, "bytes=" + size + "-", png);
            assertWholeFile(path, "bytes=999999-1000000", png);
            assertWholeFile(path, "bytes=23-8", png);
            assertWholeFile(path, "bytes=-0", png);
            assertWholeFile(path, "bytes=-" + (size + 1), png);
            assertWholeFile(path, "bytes=0-1,4-5", png);
            assertWholeFile(path, "bytes=abc-def", png);
            assertWholeFile(path, "items=0-1", png);
        } finally {
            held.close();
        }
    }

    @Test
    void headSendsTheHeadersAndNoBody() throws Exception {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        Held held = holdPublishing(png);
        try {
            String path = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                    "slide.png");

            String whole = rawHead(path, null);
            assertTrue(whole.startsWith("HTTP/1.1 200 "), whole);
            assertHeadHeaders(whole, png.length);
            assertTrue(whole.endsWith("\r\n\r\n"), "HEAD sent a body: " + whole);

            String ranged = rawHead(path, "bytes=8-23");
            assertTrue(ranged.startsWith("HTTP/1.1 200 "), ranged);
            assertHeadHeaders(ranged, png.length);
            assertFalse(ranged.toLowerCase(Locale.ROOT).contains("content-range:"), ranged);
            assertTrue(ranged.endsWith("\r\n\r\n"), "HEAD sent a body: " + ranged);
        } finally {
            held.close();
        }
    }

    @Test
    void tamperedExpiredFinishedAndUnrelatedTokensAreNotFound() throws Exception {
        byte[] png = MediaFixtures.png(32, 32, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        Held held = holdPublishing(png);
        UUID otherAccount = UUID.randomUUID();
        UUID otherPublication = UUID.randomUUID();
        UUID otherItem = UUID.randomUUID();
        try (Connection db = database()) {
            PublicationMediaSeeds.insert(db, otherAccount, otherPublication, otherItem, null, "PUBLISHING");
            String live = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                    "slide.png");
            assertNotFound(flip(live), held.assetId);
            assertNotFound(link(held.assetId, held.publicationId, Instant.now().minus(1, ChronoUnit.MINUTES), null,
                    "slide.png"), held.assetId);
            assertNotFound(link(held.assetId, otherPublication, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                    "slide.png"), held.assetId);

            PublicationMediaSeeds.updateStatus(db, held.publicationId, "PUBLISHED");
            assertNotFound(live, held.assetId);

            PublicationMediaSeeds.updateStatus(db, held.publicationId, "PUBLISHING");
            byte[] again = given().when().get(live).then().statusCode(200).extract().asByteArray();
            assertArrayEquals(png, again);
        } finally {
            try (Connection db = database()) {
                PublicationMediaSeeds.delete(db, otherAccount, otherPublication);
            } catch (SQLException ignored) {
            }
            held.close();
        }
    }

    @Test
    void assetIdCannotBeUsedAsAToken() throws Exception {
        byte[] png = MediaFixtures.png(16, 16, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        Held held = holdPublishing(png);
        try {
            given()
                    .when().get("/public/media/" + held.assetId + "/slide.png")
                    .then()
                    .statusCode(404)
                    .contentType("application/problem+json")
                    .body("title", equalTo("Not Found"))
                    .body("status", equalTo(404))
                    .body("detail", nullValue());

            given()
                    .when().get("/public/media/" + held.publicationId + "/slide.png")
                    .then()
                    .statusCode(404)
                    .contentType("application/problem+json");

            given()
                    .when().get("/api/v1/media/" + held.assetId + "/content")
                    .then()
                    .statusCode(401);
        } finally {
            held.close();
        }
    }

    @Test
    void jpegVariantIsHiddenUntilTheDerivedFileExists() throws Exception {
        byte[] png = MediaFixtures.png(8, 8, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        byte[] jpeg = MediaFixtures.jpeg(8, 8);
        Held held = holdPublishing(png);
        try {
            String variant = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), "jpeg",
                    "slide.jpg");
            given().when().get(variant).then().statusCode(404);

            writeVariant(held.assetId, jpeg);
            byte[] downloaded = given()
                    .when().get(variant)
                    .then()
                    .statusCode(200)
                    .contentType("image/jpeg")
                    .header("Cache-Control", equalTo("private, no-store"))
                    .extract().asByteArray();
            assertArrayEquals(jpeg, downloaded);

            byte[] original = given()
                    .when().get(link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES), null,
                            "slide.png"))
                    .then()
                    .statusCode(200)
                    .contentType("image/png")
                    .extract().asByteArray();
            assertArrayEquals(png, original);
        } finally {
            held.close();
        }
    }

    @Test
    void registeredJpegVariantIsServedFromContentAddressedStorage() throws Exception {
        byte[] png = MediaFixtures.transparentPng(1080, 1350);
        Held held = holdPublishing(png);
        try {
            byte[] jpeg = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().post("/api/v1/media/" + held.assetId + "/variants/jpeg")
                    .then()
                    .statusCode(200)
                    .contentType("image/jpeg")
                    .extract().asByteArray();
            String variant = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES),
                    "jpeg", "slide.jpg");

            byte[] downloaded = given()
                    .when().get(variant)
                    .then()
                    .statusCode(200)
                    .contentType("image/jpeg")
                    .header("Cache-Control", equalTo("private, no-store"))
                    .extract().asByteArray();

            assertArrayEquals(jpeg, downloaded);
        } finally {
            held.close();
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + held.assetId)
                    .then()
                    .statusCode(204);
        }
    }

    @Test
    void registeredOriginalJpegIsServedThroughItsSignedVariantLink() throws Exception {
        byte[] jpeg = MediaFixtures.jpeg(1080, 1350);
        Held held = holdPublishing(jpeg, "slide.jpg", "image/jpeg");
        try {
            byte[] prepared = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().post("/api/v1/media/" + held.assetId + "/variants/jpeg")
                    .then()
                    .statusCode(200)
                    .contentType("image/jpeg")
                    .extract().asByteArray();
            String variant = link(held.assetId, held.publicationId, Instant.now().plus(15, ChronoUnit.MINUTES),
                    "jpeg", "slide.jpg");

            byte[] downloaded = given()
                    .when().get(variant)
                    .then()
                    .statusCode(200)
                    .contentType("image/jpeg")
                    .header("Cache-Control", equalTo("private, no-store"))
                    .extract().asByteArray();

            assertArrayEquals(jpeg, prepared);
            assertArrayEquals(jpeg, downloaded);
        } finally {
            held.close();
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + held.assetId)
                    .then()
                    .statusCode(204);
        }
    }

    private static void assertWholeFile(String path, String range, byte[] file) {
        byte[] body = withRange(range)
                .when().get(path)
                .then()
                .statusCode(200)
                .header("Content-Range", nullValue())
                .header("Content-Length", equalTo(String.valueOf(file.length)))
                .header("Accept-Ranges", equalTo("bytes"))
                .header("Cache-Control", equalTo("private, no-store"))
                .header("X-Robots-Tag", equalTo("noindex"))
                .contentType("image/png")
                .extract().asByteArray();
        assertArrayEquals(file, body, "whole file expected for " + range);
    }

    private static void assertPartial(String path, String range, byte[] file, int start, int end) {
        byte[] body = withRange(range)
                .when().get(path)
                .then()
                .statusCode(206)
                .header("Content-Range", equalTo("bytes " + start + "-" + end + "/" + file.length))
                .header("Content-Length", equalTo(String.valueOf(end - start + 1)))
                .header("Accept-Ranges", equalTo("bytes"))
                .header("Cache-Control", equalTo("private, no-store"))
                .header("X-Robots-Tag", equalTo("noindex"))
                .contentType("image/png")
                .extract().asByteArray();
        assertArrayEquals(Arrays.copyOfRange(file, start, end + 1), body, range);
    }

    private static RequestSpecification withRange(String range) {
        return range == null ? given() : given().header("Range", range);
    }

    private static void assertHeadHeaders(String response, int length) {
        String head = response.toLowerCase(Locale.ROOT);
        assertTrue(head.contains("content-length: " + length + "\r\n"), response);
        assertTrue(head.contains("content-type: image/png\r\n"), response);
        assertTrue(head.contains("accept-ranges: bytes\r\n"), response);
        assertTrue(head.contains("cache-control: private, no-store\r\n"), response);
        assertTrue(head.contains("x-robots-tag: noindex\r\n"), response);
    }

    private static String rawHead(String path, String range) throws IOException {
        URI server = URI.create(RestAssured.baseURI);
        String request = "HEAD " + path + " HTTP/1.1\r\nHost: " + server.getHost() + "\r\nConnection: close\r\n"
                + (range == null ? "" : "Range: " + range + "\r\n") + "\r\n";
        try (Socket socket = new Socket(server.getHost(), RestAssured.port)) {
            socket.setSoTimeout(2_000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return readUntilTheServerStops(socket.getInputStream());
        }
    }

    private static String readUntilTheServerStops(InputStream in) throws IOException {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        try {
            int next = in.read();
            while (next >= 0) {
                response.write(next);
                next = in.read();
            }
        } catch (SocketTimeoutException open) {
            assertTrue(response.size() > 0, "no response before the timeout");
        }
        return response.toString(StandardCharsets.ISO_8859_1);
    }

    protected Map<String, String> datasource() {
        return Map.of(
                "quarkus.datasource.jdbc.url", ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                "quarkus.datasource.username", ConfigProvider.getConfig().getValue("quarkus.datasource.username", String.class),
                "quarkus.datasource.password",
                ConfigProvider.getConfig().getValue("quarkus.datasource.password", String.class));
    }

    private Held holdPublishing(byte[] png) throws Exception {
        return holdPublishing(png, "slide.png", "image/png");
    }

    private Held holdPublishing(byte[] file, String filename, String contentType) throws Exception {
        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, file, contentType)
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id");
        UUID assetId = UUID.fromString(id);
        UUID accountId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        try (Connection db = database()) {
            PublicationMediaSeeds.insert(db, accountId, publicationId, itemId, assetId, "PUBLISHING");
        }
        return new Held(assetId, accountId, publicationId);
    }

    private void assertNotFound(String path, UUID assetId) {
        String body = given()
                .when().get(path)
                .then()
                .statusCode(404)
                .header("Cache-Control", equalTo("private, no-store"))
                .contentType("application/problem+json")
                .body("title", equalTo("Not Found"))
                .body("detail", nullValue())
                .extract().asString();
        assertFalse(body.contains("signature") || body.contains("expired") || body.contains(assetId.toString()));
    }

    private static String link(UUID assetId, UUID publicationId, Instant expiresAt, String variant, String filename) {
        String token = PublicMediaToken.sign(SecurityTestResource.PUBLIC_MEDIA_SIGNING_KEY, Owners.freshAdmin(), assetId,
                publicationId,
                expiresAt, variant);
        return "/public/media/" + token + "/" + filename;
    }

    private static String flip(String path) {
        int slash = path.lastIndexOf('/');
        String token = path.substring("/public/media/".length(), slash);
        int macStart = token.indexOf('.') + 1;
        char first = token.charAt(macStart);
        char replacement = first == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, macStart) + replacement + token.substring(macStart + 1);
        return "/public/media/" + tampered + path.substring(slash);
    }

    private void writeVariant(UUID assetId, byte[] bytes) throws Exception {
        String storagePath;
        try (Connection db = database();
                PreparedStatement query = db.prepareStatement("select storage_path from media_asset where id = ?")) {
            query.setObject(1, assetId);
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalStateException("Missing media asset " + assetId);
                }
                storagePath = rows.getString(1);
            }
        }
        java.nio.file.Path file = SecurityTestResource.mediaRoot().resolve(storagePath + ".jpeg");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private Connection database() throws SQLException {
        Map<String, String> datasource = datasource();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(datasource.get("quarkus.datasource.jdbc.url"), credentials);
    }

    private final class Held implements AutoCloseable {
        private final UUID assetId;
        private final UUID accountId;
        private final UUID publicationId;

        private Held(UUID assetId, UUID accountId, UUID publicationId) {
            this.assetId = assetId;
            this.accountId = accountId;
            this.publicationId = publicationId;
        }

        @Override
        public void close() {
            try (Connection db = database()) {
                PublicationMediaSeeds.delete(db, accountId, publicationId);
            } catch (SQLException ignored) {
            }
        }
    }
}
