package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.http.ContentType;

@QuarkusIntegrationTest
class PublicationResourceIT {

    DevServicesContext devServices;

    @Test
    void createsSchedulesAndApprovesPublicationInPackagedApplication() throws Exception {
        String slug = "it-series-" + UUID.randomUUID().toString().substring(0, 8);
        UUID accountId = UUID.randomUUID();
        int duration = 15_000 + (int) (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % 165_000);
        UUID mediaId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "short.mp4", MediaFixtures.mp4Header(1080, 1920, 1000, duration), "video/mp4")
                .when().post("/api/v1/media")
                .then().statusCode(201)
                .extract().path("id"));

        try (Connection db = database();
                PreparedStatement insertAcct = db.prepareStatement(
                        """
                                insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                                values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'YOUTUBE', ?, ?, 'YouTube IT', 'ACTIVE', ?, ?)
                                """)) {
            Instant now = Instant.now();
            insertAcct.setObject(1, accountId);
            insertAcct.setString(2, "yt-" + accountId);
            insertAcct.setString(3, "@yt-" + accountId);
            insertAcct.setTimestamp(4, Timestamp.from(now));
            insertAcct.setTimestamp(5, Timestamp.from(now));
            insertAcct.executeUpdate();
        }

        try {
            String editorKey = ApiKeys.secretWith("editor");
            String approverKey = ApiKeys.secretWith("approver");

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("slug", slug, "title", "IT Series"))
                    .when().post("/api/v1/series")
                    .then().statusCode(201);

            UUID postId = UUID.fromString(ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("ordinal", 1, "slug", "it-post-1", "title", "IT Post 1"))
                    .when().post("/api/v1/series/" + slug + "/posts")
                    .then().statusCode(201).extract().path("id"));

            UUID pubId = UUID.fromString(ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of(
                            "postId", postId,
                            "accountId", accountId,
                            "format", "YOUTUBE_SHORT",
                            "items", List.of(Map.of(
                                    "position", 0,
                                    "title", "IT Short",
                                    "text", "Short description",
                                    "media", List.of(Map.of(
                                            "mediaAssetId", mediaId,
                                            "position", 0,
                                            "role", "PRIMARY"))))))
                    .when().post("/api/v1/publications")
                    .then()
                    .statusCode(201)
                    .body("status", equalTo("DRAFT"))
                    .extract().path("id"));

            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("scheduledAt", Instant.now().plus(Duration.ofDays(2)).toString()))
                    .when().post("/api/v1/publications/" + pubId + "/schedule")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("SCHEDULED"));

            ApiKeys.withKey(approverKey)
                    .when().post(Versions.approvePath(pubId))
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"));
        } finally {
            try (Connection db = database()) {
                try (PreparedStatement delPub = db.prepareStatement("delete from publication where account_id = ?")) {
                    delPub.setObject(1, accountId);
                    delPub.executeUpdate();
                }
                try (PreparedStatement delAcct = db.prepareStatement("delete from social_account where id = ?")) {
                    delAcct.setObject(1, accountId);
                    delAcct.executeUpdate();
                }
                try (PreparedStatement delPosts = db.prepareStatement(
                        "delete from post where series_id in (select id from series where slug = ?)")) {
                    delPosts.setString(1, slug);
                    delPosts.executeUpdate();
                }
                try (PreparedStatement delSeries = db.prepareStatement("delete from series where slug = ?")) {
                    delSeries.setString(1, slug);
                    delSeries.executeUpdate();
                }
            }
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + mediaId);
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
