package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@QuarkusTest
class PublicationResourceTest {

    @Test
    void seriesAndPostsCrudAndConflicts() throws Exception {
        String slug = "series-" + UUID.randomUUID().toString().substring(0, 8);
        try {
            Response created = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of("slug", slug, "title", "Experiment 1", "timezone", "America/Sao_Paulo"))
                    .when().post("/api/v1/series")
                    .then()
                    .statusCode(201)
                    .body("slug", equalTo(slug))
                    .body("timezone", equalTo("America/Sao_Paulo"))
                    .extract().response();
            UUID seriesId = UUID.fromString(created.path("id"));

            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of("slug", slug, "title", "Duplicate", "timezone", "UTC"))
                    .when().post("/api/v1/series")
                    .then()
                    .statusCode(409)
                    .contentType("application/problem+json");

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/series/" + slug)
                    .then()
                    .statusCode(200)
                    .body("id", equalTo(seriesId.toString()));

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/series/missing-" + UUID.randomUUID())
                    .then()
                    .statusCode(404)
                    .contentType("application/problem+json");

            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of("ordinal", 1, "slug", "post-01", "title", "Day 1", "plannedDate", "2027-01-10"))
                    .when().post("/api/v1/series/" + slug + "/posts")
                    .then()
                    .statusCode(201)
                    .body("ordinal", equalTo(1))
                    .body("plannedDate", equalTo("2027-01-10"));

            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of("ordinal", 1, "slug", "post-dup", "title", "Dup"))
                    .when().post("/api/v1/series/" + slug + "/posts")
                    .then()
                    .statusCode(409)
                    .contentType("application/problem+json");

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/series/" + slug + "/posts")
                    .then()
                    .statusCode(200)
                    .body("size()", equalTo(1))
                    .body("[0].slug", equalTo("post-01"));

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .contentType(ContentType.JSON)
                    .body(Map.of("slug", "forbidden-" + UUID.randomUUID().toString().substring(0, 8), "title", "Nope"))
                    .when().post("/api/v1/series")
                    .then()
                    .statusCode(403);
        } finally {
            deleteSeriesBySlug(slug);
        }
    }

    @Test
    void enforcesValidationRulesAndAiFlagLifecycle() throws Exception {
        UUID xAccount = UUID.randomUUID();
        UUID ytAccount = UUID.randomUUID();
        UUID pngId = uploadMedia("slide.png", "image/png", MediaFixtures.png(1080, 1080, uniqueTail()));
        UUID shortVideoId = uploadMedia("short.mp4", "video/mp4",
                MediaFixtures.mp4Header(1080, 1920, 1000, uniqueMp4Duration()));

        try (Connection db = database()) {
            insertAccount(db, xAccount, "X");
            insertAccount(db, ytAccount, "YOUTUBE");
        }

        try {
            String editorKey = ApiKeys.secretWith("editor");
            String approverKey = ApiKeys.secretWith("approver");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", xAccount,
                            "format", "X_THREAD",
                            "items", List.of(Map.of("position", 0, "text", "a".repeat(281)))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");

            String urlWithText = "b".repeat(257) + "https://example.com/very/long/url/exceeding/23/characters";
            UUID urlPubId = UUID.fromString(ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", xAccount,
                            "format", "X_THREAD",
                            "items", List.of(Map.of("position", 0, "text", urlWithText))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(201)
                    .body("aiGenerated", equalTo(false))
                    .body("createdAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T.*Z$"))
                    .extract().path("id"));

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", ytAccount,
                            "format", "X_THREAD",
                            "items", List.of(Map.of("position", 0, "text", "Wrong network"))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", ytAccount,
                            "format", "YOUTUBE_SHORT",
                            "items", List.of(Map.of(
                                    "position", 0,
                                    "text", "Missing title",
                                    "media", List.of(Map.of(
                                            "mediaAssetId", shortVideoId,
                                            "position", 0,
                                            "role", "PRIMARY"))))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", ytAccount,
                            "format", "YOUTUBE_SHORT",
                            "items", List.of(Map.of(
                                    "position", 0,
                                    "title", "Short title",
                                    "text", "Wrong media type",
                                    "media", List.of(Map.of(
                                            "mediaAssetId", pngId,
                                            "position", 0,
                                            "role", "PRIMARY"))))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");

            Response createdShort = ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", ytAccount,
                            "format", "YOUTUBE_SHORT",
                            "aiGenerated", true,
                            "items", List.of(Map.of(
                                    "position", 0,
                                    "title", "Valid Short",
                                    "text", "Short description",
                                    "media", List.of(Map.of(
                                            "mediaAssetId", shortVideoId,
                                            "position", 0,
                                            "role", "PRIMARY"))))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(201)
                    .header("ETag", "\"0\"")
                    .body("aiGenerated", equalTo(true))
                    .extract().response();
            UUID shortId = UUID.fromString(createdShort.path("id"));

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("scheduledAt", Instant.now().minusSeconds(60).toString()))
                    .when().post("/api/v1/publications/" + urlPubId + "/schedule")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("scheduledAt", Instant.now().plus(Duration.ofDays(1)).toString()))
                    .when().post("/api/v1/publications/" + shortId + "/schedule")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("SCHEDULED"));

            ApiKeys.withKey(approverKey)
                    .when().post(Versions.approvePath(shortId))
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"))
                    .body("approvedAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T.*Z$"));

            String approvedVersion = ApiKeys.withKey(editorKey)
                    .when().get("/api/v1/publications/" + shortId)
                    .then()
                    .statusCode(200)
                    .extract().path("version").toString();

            ApiKeys.withKey(editorKey)
                    .header("If-Match", "\"" + approvedVersion + "\"")
                    .contentType(ContentType.JSON)
                    .body(Map.of("aiGenerated", false))
                    .when().patch("/api/v1/publications/" + shortId)
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");
        } finally {
            deleteAccountAndMedia(xAccount, pngId, shortVideoId);
            deleteAccountAndMedia(ytAccount);
        }
    }

    @Test
    void supportsFullLifecyclePatchIfMatchFiltersKeysetPagingBulkApproveAndOpenApi() throws Exception {
        String slug = "pub-series-" + UUID.randomUUID().toString().substring(0, 8);
        UUID xAccount = UUID.randomUUID();
        UUID pngId = uploadMedia("img.png", "image/png", MediaFixtures.png(800, 800, uniqueTail()));
        try (Connection db = database()) {
            insertAccount(db, xAccount, "X");
        }

        try {
            String readerKey = ApiKeys.secretWith("reader");
            String editorKey = ApiKeys.secretWith("editor");
            String approverKey = ApiKeys.secretWith("approver");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("slug", slug, "title", "Lifecycle Series", "timezone", "America/Sao_Paulo"))
                    .when().post("/api/v1/series")
                    .then().statusCode(201);

            UUID postId = UUID.fromString(ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("ordinal", 1, "slug", "p1", "title", "Post 1"))
                    .when().post("/api/v1/series/" + slug + "/posts")
                    .then().statusCode(201).extract().path("id"));

            UUID pub1 = createDraftX(editorKey, postId, xAccount, "First draft", pngId);
            UUID pub2 = createDraftX(editorKey, postId, xAccount, "Second draft", null);
            UUID pub3 = createDraftX(editorKey, postId, xAccount, "Third draft", null);

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("aiGenerated", true))
                    .when().patch("/api/v1/publications/" + pub1)
                    .then()
                    .statusCode(412)
                    .contentType("application/problem+json");

            ApiKeys.withKey(editorKey)
                    .header("If-Match", "\"999\"")
                    .contentType(ContentType.JSON)
                    .body(Map.of("aiGenerated", true))
                    .when().patch("/api/v1/publications/" + pub1)
                    .then()
                    .statusCode(412)
                    .contentType("application/problem+json");

            ApiKeys.withKey(editorKey)
                    .header("If-Match", "\"0\"")
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "aiGenerated", true,
                            "items", List.of(Map.of("position", 0, "text", "Edited first draft"))))
                    .when().patch("/api/v1/publications/" + pub1)
                    .then()
                    .statusCode(200)
                    .header("ETag", "\"1\"")
                    .body("version", equalTo(1))
                    .body("aiGenerated", equalTo(true))
                    .body("items[0].text", equalTo("Edited first draft"));

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("localDateTime", "2027-06-01T09:00:00"))
                    .when().post("/api/v1/publications/" + pub1 + "/schedule")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("SCHEDULED"))
                    .body("scheduledAt", equalTo("2027-06-01T12:00:00Z"));

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub1 + "/approve?version=0")
                    .then().statusCode(403);
            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub1 + "/publish-now?version=0")
                    .then().statusCode(403);
            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("ids", List.of(pub1), "reviewed", Versions.reviewed(pub1)))
                    .when().post("/api/v1/publications/approve")
                    .then().statusCode(403);

            ApiKeys.withKey(readerKey)
                    .when().get("/api/v1/publications/" + pub1)
                    .then()
                    .statusCode(200)
                    .body("allowedActions", empty());

            ApiKeys.withKey(approverKey)
                    .when().get("/api/v1/publications/" + pub1)
                    .then()
                    .statusCode(200)
                    .body("allowedActions", hasItems("edit", "schedule", "approve", "publish_now", "cancel"));

            ApiKeys.withKey(approverKey)
                    .when().post(Versions.approvePath(pub1))
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"));

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub1 + "/unapprove")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("SCHEDULED"))
                    .body("approvedAt", nullValue());

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("scheduledAt", Instant.now().plus(Duration.ofDays(5)).toString()))
                    .when().post("/api/v1/publications/" + pub2 + "/schedule")
                    .then().statusCode(200);

            ApiKeys.withKey(approverKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("series", slug, "reviewed", Versions.reviewed(pub1, pub2)))
                    .when().post("/api/v1/publications/approve")
                    .then()
                    .statusCode(200)
                    .body("count", equalTo(2))
                    .body("approvedIds", hasItems(pub1.toString(), pub2.toString()));

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub3 + "/approve?version=0")
                    .then()
                    .statusCode(403);

            ApiKeys.withKey(approverKey)
                    .when().post(Versions.approvePath(pub3))
                    .then()
                    .statusCode(409)
                    .contentType("application/problem+json");

            ApiKeys.withKey(approverKey)
                    .when().post(Versions.publishNowPath(pub3))
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"))
                    .body("scheduledAt", notNullValue());

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub2 + "/cancel")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("CANCELLED"));

            seedFailedStep(pub3);
            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/publications/" + pub3 + "/retry")
                    .then().statusCode(403);
            ApiKeys.withKey(approverKey)
                    .when().post("/api/v1/publications/" + pub3 + "/retry")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"))
                    .body("failureReason", nullValue())
                    .body("steps[0].status", equalTo("PENDING"))
                    .body("steps[0].lastError", nullValue());

            Response page1 = ApiKeys.withKey(readerKey)
                    .queryParam("series", slug)
                    .queryParam("size", 2)
                    .when().get("/api/v1/publications")
                    .then()
                    .statusCode(200)
                    .body("items", hasSize(2))
                    .body("nextCursor", notNullValue())
                    .extract().response();
            String cursor = page1.path("nextCursor");

            Response page2 = ApiKeys.withKey(readerKey)
                    .queryParam("series", slug)
                    .queryParam("cursor", cursor)
                    .queryParam("size", 2)
                    .when().get("/api/v1/publications")
                    .then()
                    .statusCode(200)
                    .body("items", hasSize(1))
                    .body("nextCursor", nullValue())
                    .extract().response();

            List<String> page1Ids = page1.path("items.id");
            String page2Id = page2.path("items[0].id");
            assertNotEquals(page1Ids.get(0), page2Id);
            assertNotEquals(page1Ids.get(1), page2Id);

            ApiKeys.withKey(readerKey)
                    .queryParam("series", slug)
                    .queryParam("status", "cancelled")
                    .queryParam("network", "x")
                    .queryParam("accountId", xAccount.toString())
                    .when().get("/api/v1/publications")
                    .then()
                    .statusCode(200)
                    .body("items", hasSize(1))
                    .body("items[0].id", equalTo(pub2.toString()));

            ApiKeys.withKey(readerKey)
                    .when().get("/q/openapi")
                    .then()
                    .statusCode(200)
                    .body(containsString("/api/v1/series"))
                    .body(containsString("/api/v1/publications"))
                    .body(containsString("/api/v1/publications/{id}/approve"))
                    .body(containsString("PublicationResponse"))
                    .body(containsString("SeriesResponse"));
        } finally {
            deleteAccountAndMedia(xAccount, pngId);
            deleteSeriesBySlug(slug);
        }
    }

    @Test
    void instagramCaptionRejectsMoreThanThirtyHashtags() throws Exception {
        UUID accountId = UUID.randomUUID();
        UUID imageId = uploadMedia("slide.png", "image/png", MediaFixtures.png(1080, 1080, uniqueTail()));
        try (Connection db = database()) {
            insertAccount(db, accountId, "INSTAGRAM");
        }

        try {
            Map<String, Object> media = Map.of(
                    "mediaAssetId", imageId,
                    "position", 0,
                    "role", "PRIMARY");
            Map<String, Object> item = Map.of(
                    "position", 0,
                    "text", "#tag ".repeat(30),
                    "media", List.of(media));

            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", accountId,
                            "format", "INSTAGRAM_CAROUSEL",
                            "items", List.of(item)))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(201);

            Map<String, Object> invalidItem = Map.of(
                    "position", 0,
                    "text", "#tag ".repeat(31),
                    "media", List.of(media));
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "accountId", accountId,
                            "format", "INSTAGRAM_CAROUSEL",
                            "items", List.of(invalidItem)))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json");
        } finally {
            deleteAccountAndMedia(accountId, imageId);
        }
    }

    private static UUID createDraftX(String key, UUID postId, UUID accountId, String text, UUID mediaId) {
        Map<String, Object> item = mediaId == null
                ? Map.of("position", 0, "text", text)
                : Map.of("position", 0, "text", text,
                        "media", List.of(Map.of("mediaAssetId", mediaId, "position", 0, "role", "PRIMARY")));
        String id = ApiKeys.withKey(key)
                .contentType(ContentType.JSON)
                .body(Map.of("postId", postId, "accountId", accountId, "format", "X_THREAD", "items", List.of(item)))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id");
        return UUID.fromString(id);
    }

    private static UUID uploadMedia(String filename, String contentType, byte[] bytes) {
        Response response = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, bytes, contentType)
                .when().post("/api/v1/media");
        int status = response.statusCode();
        if (status != 201 && status != 200) {
            throw new AssertionError("Expected 201 or 200 from media upload, got " + status + ": " + response.asString());
        }
        return UUID.fromString(response.path("id"));
    }

    private static byte[] uniqueTail() {
        return UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
    }

    private static int uniqueMp4Duration() {
        return 15_000 + (int) (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % 165_000);
    }

    private void seedFailedStep(UUID publicationId) throws Exception {
        try (Connection db = database()) {
            try (PreparedStatement updatePub = db.prepareStatement(
                    "update publication set status = 'FAILED', failure_reason = 'rate limited' where id = ?")) {
                updatePub.setObject(1, publicationId);
                updatePub.executeUpdate();
            }
            try (PreparedStatement insertStep = db.prepareStatement("""
                    insert into publication_step
                    (id, publication_id, position, action, status, attempts, wait_count, last_error, updated_at)
                    values (?, ?, 0, 'create-post', 'FAILED', 3, 0, '503 upstream', ?)
                    """)) {
                insertStep.setObject(1, UUID.randomUUID());
                insertStep.setObject(2, publicationId);
                insertStep.setTimestamp(3, Timestamp.from(Instant.now()));
                insertStep.executeUpdate();
            }
        }
    }

    protected Map<String, String> datasource() {
        Config config = ConfigProvider.getConfig();
        return Map.of(
                "quarkus.datasource.jdbc.url", config.getValue("quarkus.datasource.jdbc.url", String.class),
                "quarkus.datasource.username", config.getValue("quarkus.datasource.username", String.class),
                "quarkus.datasource.password", config.getValue("quarkus.datasource.password", String.class));
    }

    private Connection database() throws Exception {
        Map<String, String> props = datasource();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    private void insertAccount(Connection db, UUID accountId, String network) throws Exception {
        Instant now = Instant.now();
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'Test', 'ACTIVE', ?, ?)
                        """)) {
            stmt.setObject(1, accountId);
            stmt.setString(2, network);
            stmt.setString(3, "ext-" + accountId);
            stmt.setString(4, "@h-" + accountId);
            stmt.setTimestamp(5, Timestamp.from(now));
            stmt.setTimestamp(6, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }

    private void deleteSeriesBySlug(String slug) throws Exception {
        try (Connection db = database()) {
            try (PreparedStatement deletePosts = db.prepareStatement(
                    "delete from post where series_id in (select id from series where slug = ?)")) {
                deletePosts.setString(1, slug);
                deletePosts.executeUpdate();
            }
            try (PreparedStatement deleteSeries = db.prepareStatement("delete from series where slug = ?")) {
                deleteSeries.setString(1, slug);
                deleteSeries.executeUpdate();
            }
        }
    }

    private void deleteAccountAndMedia(UUID accountId, UUID... mediaIds) throws Exception {
        try (Connection db = database()) {
            try (PreparedStatement deletePubs = db.prepareStatement("delete from publication where account_id = ?")) {
                deletePubs.setObject(1, accountId);
                deletePubs.executeUpdate();
            }
            try (PreparedStatement deleteAccount = db.prepareStatement("delete from social_account where id = ?")) {
                deleteAccount.setObject(1, accountId);
                deleteAccount.executeUpdate();
            }
        }
        for (UUID mediaId : mediaIds) {
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + mediaId);
        }
    }
}
