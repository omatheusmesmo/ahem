package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class UiTasksAndMetricsIT {

    private static final String SESSION_COOKIE = "ahem-session";

    DevServicesContext devServices;

    @Test
    void tasksAgendaAndMetricsRenderWithChartAndComparisonCardsInNativeImage() throws Exception {
        String slug = "it-ui-tm-" + UUID.randomUUID().toString().substring(0, 8);
        UUID seriesId = UUID.randomUUID();
        UUID post1Id = UUID.randomUUID();
        UUID post2Id = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID pub1Id = UUID.randomUUID();
        UUID pub2Id = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        Instant now = Instant.now();
        ZoneId sp = ZoneId.of("America/Sao_Paulo");
        Instant slot1 = ZonedDateTime.of(2027, 11, 1, 9, 0, 0, 0, sp).toInstant();
        Instant slot2 = ZonedDateTime.of(2027, 11, 2, 9, 0, 0, 0, sp).toInstant();

        try (Connection db = database()) {
            try (PreparedStatement stmt = db.prepareStatement(
                    "insert into series (owner_user_id, id, slug, title, timezone) values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?)")) {
                stmt.setObject(1, seriesId);
                stmt.setString(2, slug);
                stmt.setString(3, "Native UI Series");
                stmt.setString(4, "America/Sao_Paulo");
                stmt.executeUpdate();
            }
            insertPost(db, post1Id, seriesId, 1, "p1", "Native Deck");
            insertPost(db, post2Id, seriesId, 2, "p2", "Native Video");
            try (PreparedStatement stmt = db.prepareStatement(
                    """
                            insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'LINKEDIN', ?, ?, 'Native LI', 'ACTIVE', ?, ?)
                            """)) {
                stmt.setObject(1, accountId);
                stmt.setString(2, "it-li-" + accountId);
                stmt.setString(3, "@it-li-" + accountId);
                stmt.setTimestamp(4, Timestamp.from(now));
                stmt.setTimestamp(5, Timestamp.from(now));
                stmt.executeUpdate();
            }
            insertPublished(db, pub1Id, post1Id, accountId, "LINKEDIN_DOCUMENT", slot1, now);
            insertPublished(db, pub2Id, post2Id, accountId, "LINKEDIN_VIDEO", slot2, now);
            insertSnapshot(db, pub1Id, slot1.plusSeconds(48 * 3600L), 48, 1200L, 40L, 15L, "MANUAL");
            insertSnapshot(db, pub2Id, slot2.plusSeconds(48 * 3600L), 48, 1800L, 60L, 25L, "API");
            try (PreparedStatement stmt = db.prepareStatement(
                    """
                            insert into manual_task (owner_user_id, id, publication_id, kind, title, instructions, link, status, created_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, 'LINKEDIN_METRICS', 'Enter LinkedIn numbers', 'Open analytics',
                                'https://linkedin.test/native/1', 'OPEN', ?)
                            """)) {
                stmt.setObject(1, taskId);
                stmt.setObject(2, pub1Id);
                stmt.setTimestamp(3, Timestamp.from(now));
                stmt.executeUpdate();
            }
        }

        try {
            String session = given().redirects().follow(false)
                    .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                    .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                    .when().post("/ui/j_security_check")
                    .then().statusCode(302)
                    .extract().cookie(SESSION_COOKIE);

            given().cookie(SESSION_COOKIE, session)
                    .queryParam("series", slug)
                    .when().get("/ui/tasks")
                    .then()
                    .statusCode(200)
                    .body(containsString("Manual tasks"))
                    .body(containsString("ui-nav-badge"))
                    .body(containsString("Enter LinkedIn numbers"));

            given().cookie(SESSION_COOKIE, session)
                    .queryParam("series", slug)
                    .queryParam("lang", "en")
                    .when().get("/ui/agenda")
                    .then()
                    .statusCode(200)
                    .body(containsString("Native UI Series"))
                    .body(containsString("Native Deck"));

            given().cookie(SESSION_COOKIE, session)
                    .queryParam("series", slug)
                    .when().get("/ui/metrics")
                    .then()
                    .statusCode(200)
                    .body(containsString("Group comparison"))
                    .body(containsString("data-comparison-group=\"carousel\""))
                    .body(containsString("data-comparison-group=\"video\""))
                    .body(containsString("<svg "))
                    .body(containsString("ui-badge-manual"));
        } finally {
            try (Connection db = database()) {
                deleteById(db, "publication", "id", pub1Id);
                deleteById(db, "publication", "id", pub2Id);
                deleteById(db, "social_account", "id", accountId);
                deleteById(db, "post", "series_id", seriesId);
                deleteById(db, "series", "id", seriesId);
            }
        }
    }

    private static void insertPost(Connection db, UUID postId, UUID seriesId, int ordinal, String slug, String title)
            throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                "insert into post (id, series_id, ordinal, slug, title) values (?, ?, ?, ?, ?)")) {
            stmt.setObject(1, postId);
            stmt.setObject(2, seriesId);
            stmt.setInt(3, ordinal);
            stmt.setString(4, slug);
            stmt.setString(5, title);
            stmt.executeUpdate();
        }
    }

    private static void insertPublished(Connection db, UUID pubId, UUID postId, UUID accountId, String format,
            Instant publishedAt, Instant now) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at, approved_at,
                            published_at, external_id, permalink, ai_generated, version, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, 'LINKEDIN', ?, 'PUBLISHED', ?, ?, ?, ?, ?, false, 1, ?, ?)
                        """)) {
            stmt.setObject(1, pubId);
            stmt.setObject(2, postId);
            stmt.setObject(3, accountId);
            stmt.setString(4, format);
            stmt.setTimestamp(5, Timestamp.from(publishedAt));
            stmt.setTimestamp(6, Timestamp.from(publishedAt.minusSeconds(60)));
            stmt.setTimestamp(7, Timestamp.from(publishedAt));
            stmt.setString(8, "ext-" + pubId);
            stmt.setString(9, "https://linkedin.test/native/" + pubId);
            stmt.setTimestamp(10, Timestamp.from(now));
            stmt.setTimestamp(11, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }

    private static void insertSnapshot(Connection db, UUID pubId, Instant capturedAt, int hours, long impressions,
            long likes, long saves, String source) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into metric_snapshot (owner_user_id, id, publication_id, captured_at, hours_after_publish, impressions, likes,
                            saves, source)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?)
                        """)) {
            stmt.setObject(1, UUID.randomUUID());
            stmt.setObject(2, pubId);
            stmt.setTimestamp(3, Timestamp.from(capturedAt));
            stmt.setInt(4, hours);
            stmt.setLong(5, impressions);
            stmt.setLong(6, likes);
            stmt.setLong(7, saves);
            stmt.setString(8, source);
            stmt.executeUpdate();
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", props.get("quarkus.datasource.username"));
        credentials.setProperty("password", props.get("quarkus.datasource.password"));
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    private static void deleteById(Connection db, String table, String column, UUID id) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement("delete from " + table + " where " + column + " = ?")) {
            stmt.setObject(1, id);
            stmt.executeUpdate();
        }
    }
}
