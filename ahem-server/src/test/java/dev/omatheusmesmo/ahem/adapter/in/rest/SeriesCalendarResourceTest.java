package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

@QuarkusTest
class SeriesCalendarResourceTest {

    @Test
    void validateReportsConflictAndBlocksApprovalUntilForced() throws Exception {
        String slug = "cal-" + UUID.randomUUID().toString().substring(0, 8);
        UUID xAccount = UUID.randomUUID();
        try (Connection db = database()) {
            insertAccount(db, xAccount);
        }
        String approverKey = ApiKeys.secretWith("approver");
        String editorKey = ApiKeys.secretWith("editor");

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("slug", slug, "title", "Calendar series", "timezone", "America/Sao_Paulo"))
                .when().post("/api/v1/series")
                .then().statusCode(201);

        UUID postId = UUID.fromString(ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("ordinal", 1, "slug", "p1", "title", "Post 1", "plannedDate", "2027-07-01"))
                .when().post("/api/v1/series/" + slug + "/posts")
                .then().statusCode(201)
                .extract().path("id"));

        ZonedDateTime day = ZonedDateTime.of(2027, 7, 1, 10, 0, 0, 0, ZoneId.of("America/Sao_Paulo"));
        UUID pub1 = createScheduledX(editorKey, postId, xAccount, "First", day.toInstant());
        UUID pub2 = createScheduledX(editorKey, postId, xAccount, "Second", day.plusHours(2).toInstant());

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().post("/api/v1/series/" + slug + "/calendar/validate")
                .then()
                .statusCode(200)
                .body("rule", hasItem("MAX_PER_NETWORK_PER_DAY"))
                .body("size()", greaterThanOrEqualTo(1));

        ApiKeys.withKey(approverKey)
                .when().post(Versions.approvePath(pub1))
                .then()
                .statusCode(409)
                .contentType("application/problem+json");

        ApiKeys.withKey(approverKey)
                .queryParam("force", true)
                .when().post(Versions.approvePath(pub1))
                .then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"));
    }

    private static UUID createScheduledX(String key, UUID postId, UUID accountId, String text, Instant when) {
        String id = ApiKeys.withKey(key)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "postId", postId,
                        "accountId", accountId,
                        "format", "X_THREAD",
                        "items", List.of(Map.of("position", 0, "text", text))))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id");
        ApiKeys.withKey(key)
                .contentType(ContentType.JSON)
                .body(Map.of("scheduledAt", when.toString()))
                .when().post("/api/v1/publications/" + id + "/schedule")
                .then().statusCode(200);
        return UUID.fromString(id);
    }

    private static Connection database() throws Exception {
        Config config = ConfigProvider.getConfig();
        Properties props = new Properties();
        props.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        props.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        props.setProperty("PGPASSWORD", props.getProperty("password"));
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class), props);
    }

    private static void insertAccount(Connection db, UUID accountId) throws Exception {
        Instant now = Instant.now();
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'X Calendar Test', 'ACTIVE', ?, ?)
                        """)) {
            stmt.setObject(1, accountId);
            stmt.setString(2, "x-" + accountId);
            stmt.setString(3, "@x-" + accountId);
            stmt.setTimestamp(4, Timestamp.from(now));
            stmt.setTimestamp(5, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }
}
