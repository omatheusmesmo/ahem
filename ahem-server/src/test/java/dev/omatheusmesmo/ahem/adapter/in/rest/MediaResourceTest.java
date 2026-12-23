package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class MediaResourceTest {

    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";

    @Test
    void listsMediaAssetsInPages() {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        String filename = "list-" + UUID.randomUUID() + ".png";

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, png, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(201);

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("page", 0)
                .queryParam("size", 100)
                .when().get("/api/v1/media/list")
                .then()
                .statusCode(200)
                .body("originalFilename", hasItem(filename));

        given()
                .when().get("/api/v1/media/list")
                .then().statusCode(401);
    }

    @Test
    void enforcesRolesAndRejectsInvalidMagicBytes() {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));

        given()
                .multiPart("file", "img.png", png, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(401);

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .multiPart("file", "img.png", png, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(403);

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "spoofed.png", "not-a-png".getBytes(StandardCharsets.UTF_8), "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(415)
                .contentType("application/problem+json")
                .body("title", equalTo("Unsupported media file"));
    }

    @Test
    void uploadDeduplicatesLookupBySha256StreamsRangesAndGuardsDeleteOnActivePublications() throws Exception {
        byte[] pngBytes = MediaFixtures.png(1080, 1350, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));

        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "slide.png", pngBytes, "application/octet-stream")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .header("Location", notNullValue())
                .body("contentType", equalTo("image/png"))
                .body("width", equalTo(1080))
                .body("height", equalTo(1350))
                .body("sizeBytes", equalTo(pngBytes.length))
                .extract().path("id");

        String sha256 = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/media/" + id)
                .then()
                .statusCode(200)
                .body("originalFilename", equalTo("slide.png"))
                .extract().path("sha256");

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "duplicate.png", pngBytes, "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(200)
                .body("id", equalTo(id))
                .body("sha256", equalTo(sha256));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("sha256", sha256)
                .when().get("/api/v1/media")
                .then()
                .statusCode(200)
                .body("id", equalTo(id));

        byte[] downloaded = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/media/" + id + "/content")
                .then()
                .statusCode(200)
                .header("Accept-Ranges", equalTo("bytes"))
                .contentType("image/png")
                .extract().asByteArray();
        assertArrayEquals(pngBytes, downloaded);

        byte[] headBody = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().head("/api/v1/media/" + id + "/content")
                .then()
                .statusCode(200)
                .header("Accept-Ranges", equalTo("bytes"))
                .header("Content-Length", equalTo(String.valueOf(pngBytes.length)))
                .contentType("image/png")
                .extract().asByteArray();
        assertArrayEquals(new byte[0], headBody);

        byte[] partial = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .header("Range", "bytes=8-23")
                .when().get("/api/v1/media/" + id + "/content")
                .then()
                .statusCode(206)
                .header("Content-Range", equalTo("bytes 8-23/" + pngBytes.length))
                .header("Content-Length", equalTo("16"))
                .extract().asByteArray();
        assertArrayEquals(Arrays.copyOfRange(pngBytes, 8, 24), partial);

        byte[] ignored = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .header("Range", "bytes=999999-1000000")
                .when().get("/api/v1/media/" + id + "/content")
                .then()
                .statusCode(200)
                .header("Content-Length", equalTo(String.valueOf(pngBytes.length)))
                .contentType("image/png")
                .extract().asByteArray();
        assertArrayEquals(pngBytes, ignored);

        UUID assetId = UUID.fromString(id);
        UUID accountId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        try (Connection db = database()) {
            seedPublicationReference(db, accountId, publicationId, itemId, assetId, "DRAFT");
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + id)
                    .then()
                    .statusCode(409)
                    .contentType("application/problem+json");

            try (PreparedStatement update = db.prepareStatement("update publication set status = 'PUBLISHED' where id = ?")) {
                update.setObject(1, publicationId);
                update.executeUpdate();
            }

            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + id)
                    .then()
                    .statusCode(204);

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/media/" + id)
                    .then()
                    .statusCode(404);
        } finally {
            cleanupPublication(accountId, publicationId);
        }
    }

    @Test
    void uploadsPdfAndDeletesUnreferencedAsset() {
        byte[] pdf = MediaFixtures.pdf();
        byte[] uniquePdf = Arrays.copyOf(pdf, pdf.length + 16);
        byte[] suffix = UUID.randomUUID().toString().substring(0, 16).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(suffix, 0, uniquePdf, pdf.length, 16);

        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "deck.pdf", uniquePdf, "application/pdf")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .body("contentType", equalTo("application/pdf"))
                .extract().path("id");

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().delete("/api/v1/media/" + id)
                .then()
                .statusCode(204);
    }

    protected Map<String, String> datasource() {
        Config config = ConfigProvider.getConfig();
        return Map.of(
                URL, config.getValue(URL, String.class),
                USERNAME, config.getValue(USERNAME, String.class),
                PASSWORD, config.getValue(PASSWORD, String.class));
    }

    private Connection database() throws SQLException {
        Map<String, String> datasource = datasource();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(datasource.get(URL), credentials);
    }

    private static void seedPublicationReference(
            Connection db,
            UUID accountId,
            UUID publicationId,
            UUID itemId,
            UUID mediaAssetId,
            String status) throws SQLException {
        Timestamp now = Timestamp.from(Instant.now());
        try (PreparedStatement account = db.prepareStatement(
                "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'ACTIVE', ?, ?)")) {
            account.setObject(1, accountId);
            account.setString(2, "ext-" + accountId);
            account.setString(3, "@media-" + accountId);
            account.setTimestamp(4, now);
            account.setTimestamp(5, now);
            account.executeUpdate();
        }
        try (PreparedStatement pub = db.prepareStatement(
                "insert into publication (owner_user_id, id, account_id, network, format, status, version, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, 'X', 'X_THREAD', ?, 0, ?, ?)")) {
            pub.setObject(1, publicationId);
            pub.setObject(2, accountId);
            pub.setString(3, status);
            pub.setTimestamp(4, now);
            pub.setTimestamp(5, now);
            pub.executeUpdate();
        }
        try (PreparedStatement item = db.prepareStatement(
                "insert into publication_item (id, publication_id, position, text) values (?, ?, 0, 'hello')")) {
            item.setObject(1, itemId);
            item.setObject(2, publicationId);
            item.executeUpdate();
        }
        try (PreparedStatement link = db.prepareStatement(
                "insert into publication_item_media (item_id, media_asset_id, position, role)"
                        + " values (?, ?, 0, 'PRIMARY')")) {
            link.setObject(1, itemId);
            link.setObject(2, mediaAssetId);
            link.executeUpdate();
        }
    }

    private void cleanupPublication(UUID accountId, UUID publicationId) {
        try (Connection db = database()) {
            try (PreparedStatement deletePub = db.prepareStatement("delete from publication where id = ?")) {
                deletePub.setObject(1, publicationId);
                deletePub.executeUpdate();
            }
            try (PreparedStatement deleteAcc = db.prepareStatement("delete from social_account where id = ?")) {
                deleteAcc.setObject(1, accountId);
                deleteAcc.executeUpdate();
            }
        } catch (SQLException ignored) {
        }
    }
}
