package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class SeriesAgendaResourceTest {

    @Test
    void rendersAgendaInJsonAndMarkdownForThreeDaySeriesInPortugueseAndEnglish() throws Exception {
        String slug = "agenda-" + UUID.randomUUID().toString().substring(0, 8);
        UUID seriesId = UUID.randomUUID();
        UUID post1 = UUID.randomUUID();
        UUID post2 = UUID.randomUUID();
        UUID post3 = UUID.randomUUID();
        UUID xAccount = UUID.randomUUID();
        UUID liAccount = UUID.randomUUID();
        UUID pubDay1 = UUID.randomUUID();
        UUID pubDay2 = UUID.randomUUID();
        UUID pubDay3 = UUID.randomUUID();
        UUID openTaskId = UUID.randomUUID();
        UUID doneTaskId = UUID.randomUUID();
        ZoneId zone = ZoneId.of("America/Sao_Paulo");
        Instant now = Instant.now();

        ZonedDateTime day1 = ZonedDateTime.of(2027, 8, 2, 10, 0, 0, 0, zone);
        ZonedDateTime day2 = ZonedDateTime.of(2027, 8, 3, 9, 30, 0, 0, zone);
        ZonedDateTime day3 = ZonedDateTime.of(2027, 8, 4, 17, 0, 0, 0, zone);

        try (Connection db = database()) {
            insertSeries(db, seriesId, slug, "Launch Log", "America/Sao_Paulo");
            insertPost(db, post1, seriesId, 1, "post-1", "Opening thread");
            insertPost(db, post2, seriesId, 2, "post-2", "Architecture notes");
            insertPost(db, post3, seriesId, 3, "post-3", "Demo recap");
            insertAccount(db, xAccount, "X", now);
            insertAccount(db, liAccount, "LINKEDIN", now);

            insertPublication(db, pubDay1, post1, xAccount, "X", "X_THREAD", "PUBLISHED",
                    day1.toInstant(), "https://x.test/ahem/status/1", now);
            insertPublication(db, pubDay2, post2, liAccount, "LINKEDIN", "LINKEDIN_DOCUMENT", "SCHEDULED",
                    day2.toInstant(), null, now);
            insertPublication(db, pubDay3, post3, xAccount, "X", "X_THREAD", "NEEDS_ATTENTION",
                    day3.toInstant(), null, now);

            insertTask(db, openTaskId, pubDay1, "MANUAL_CHECK", "Confirm AI label",
                    "Review label setting on the published post.", "https://x.test/ahem/status/1", "OPEN", now, null);
            insertTask(db, doneTaskId, pubDay2, "OLD_CHECK", "Already finished task",
                    "Should not appear in agenda.", null, "DONE", now, now);
        }

        try {
            String readerKey = ApiKeys.secretWith("reader");
            String editorKey = ApiKeys.secretWith("editor");

            ApiKeys.withKey(readerKey)
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(200)
                    .body("seriesSlug", equalTo(slug))
                    .body("language", equalTo("pt"))
                    .body("days", hasSize(3))
                    .body("days[0].date", equalTo("2027-08-02"))
                    .body("days[0].publications[0].localTime", equalTo("10:00"))
                    .body("days[0].publications[0].network", equalTo("x"))
                    .body("days[0].publications[0].format", equalTo("X_THREAD"))
                    .body("days[0].publications[0].status", equalTo("PUBLISHED"))
                    .body("days[0].publications[0].permalink", equalTo("https://x.test/ahem/status/1"))
                    .body("days[0].publications[0].tasks", hasSize(1))
                    .body("days[0].publications[0].tasks[0].id", equalTo(openTaskId.toString()))
                    .body("days[1].date", equalTo("2027-08-03"))
                    .body("days[1].publications[0].localTime", equalTo("09:30"))
                    .body("days[1].publications[0].status", equalTo("SCHEDULED"))
                    .body("days[1].publications[0].tasks", hasSize(0))
                    .body("days[2].date", equalTo("2027-08-04"))
                    .body("days[2].publications[0].status", equalTo("NEEDS_ATTENTION"));

            String ptMarkdown = ApiKeys.withKey(readerKey)
                    .accept("text/markdown")
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(200)
                    .contentType(containsString("text/markdown"))
                    .extract().asString();

            assertTrue(ptMarkdown.contains("# Launch Log"), ptMarkdown);
            assertTrue(ptMarkdown.contains("## 2027-08-02 (segunda-feira)"), ptMarkdown);
            assertTrue(ptMarkdown.contains("## 2027-08-03 (terça-feira)"), ptMarkdown);
            assertTrue(ptMarkdown.contains("## 2027-08-04 (quarta-feira)"), ptMarkdown);
            assertTrue(ptMarkdown.contains(
                    "- [x] 10:00 | X | X_THREAD | Opening thread | publicado | https://x.test/ahem/status/1"),
                    ptMarkdown);
            assertTrue(ptMarkdown.contains("- [ ] 09:30 | LinkedIn | LINKEDIN_DOCUMENT | Architecture notes | agendado"),
                    ptMarkdown);
            assertTrue(ptMarkdown.contains("  - [ ] Confirm AI label: Review label setting on the published post."
                    + " (https://x.test/ahem/status/1)"), ptMarkdown);
            assertFalse(ptMarkdown.contains("Already finished task"), ptMarkdown);
            assertFalse(ptMarkdown.contains("\u2014"), ptMarkdown);
            assertFalse(ptMarkdown.contains("\u2013"), ptMarkdown);

            String enMarkdown = ApiKeys.withKey(readerKey)
                    .accept("text/markdown")
                    .queryParam("lang", "en")
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(200)
                    .extract().asString();

            assertTrue(enMarkdown.contains("## 2027-08-02 (Monday)"), enMarkdown);
            assertTrue(enMarkdown.contains("## 2027-08-03 (Tuesday)"), enMarkdown);
            assertTrue(enMarkdown.contains("## 2027-08-04 (Wednesday)"), enMarkdown);
            assertTrue(enMarkdown.contains("published | https://x.test/ahem/status/1"), enMarkdown);
            assertTrue(enMarkdown.contains("scheduled"), enMarkdown);
            assertTrue(enMarkdown.contains("needs attention"), enMarkdown);

            ApiKeys.withKey(readerKey)
                    .queryParam("status", "OPEN")
                    .queryParam("series", slug)
                    .when().get("/api/v1/tasks")
                    .then()
                    .statusCode(200)
                    .body("size()", equalTo(1))
                    .body("[0].id", equalTo(openTaskId.toString()));

            ApiKeys.withKey(readerKey)
                    .when().post("/api/v1/tasks/" + openTaskId + "/complete")
                    .then()
                    .statusCode(403);

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/tasks/" + openTaskId + "/complete")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("DONE"));

            String afterDone = ApiKeys.withKey(readerKey)
                    .accept("text/markdown")
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(200)
                    .extract().asString();
            assertEquals(-1, afterDone.indexOf("Confirm AI label"), afterDone);

            ApiKeys.withKey(readerKey)
                    .queryParam("lang", "fr")
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(422)
                    .contentType(containsString("application/problem+json"));

            ApiKeys.withKey(readerKey)
                    .when().get("/api/v1/series/missing-" + slug + "/agenda")
                    .then()
                    .statusCode(404)
                    .contentType(containsString("application/problem+json"));

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/tasks/" + doneTaskId + "/dismiss")
                    .then()
                    .statusCode(422)
                    .contentType(containsString("application/problem+json"));
        } finally {
            try (Connection db = database()) {
                deleteById(db, "publication", "id", pubDay1);
                deleteById(db, "publication", "id", pubDay2);
                deleteById(db, "publication", "id", pubDay3);
                deleteById(db, "social_account", "id", xAccount);
                deleteById(db, "social_account", "id", liAccount);
                deleteById(db, "post", "series_id", seriesId);
                deleteById(db, "series", "id", seriesId);
            }
        }
    }

    private static Connection database() throws Exception {
        Config config = ConfigProvider.getConfig();
        Properties props = new Properties();
        props.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        props.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        props.setProperty("PGPASSWORD", props.getProperty("password"));
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class), props);
    }

    private static void insertSeries(Connection db, UUID id, String slug, String title, String tz) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                "insert into series (owner_user_id, id, slug, title, timezone) values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?)")) {
            stmt.setObject(1, id);
            stmt.setString(2, slug);
            stmt.setString(3, title);
            stmt.setString(4, tz);
            stmt.executeUpdate();
        }
    }

    private static void insertPost(Connection db, UUID id, UUID seriesId, int ordinal, String slug, String title)
            throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                "insert into post (id, series_id, ordinal, slug, title) values (?, ?, ?, ?, ?)")) {
            stmt.setObject(1, id);
            stmt.setObject(2, seriesId);
            stmt.setInt(3, ordinal);
            stmt.setString(4, slug);
            stmt.setString(5, title);
            stmt.executeUpdate();
        }
    }

    private static void insertAccount(Connection db, UUID id, String network, Instant now) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)
                        """)) {
            stmt.setObject(1, id);
            stmt.setString(2, network);
            stmt.setString(3, "ext-" + id);
            stmt.setString(4, "@agenda-" + id);
            stmt.setString(5, "Agenda Test " + network);
            stmt.setTimestamp(6, Timestamp.from(now));
            stmt.setTimestamp(7, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }

    private static void insertPublication(Connection db, UUID id, UUID postId, UUID accountId, String network,
            String format, String status, Instant scheduledAt, String permalink, Instant now) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at,
                            published_at, permalink, ai_generated, version, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?, ?, false, 0, ?, ?)
                        """)) {
            stmt.setObject(1, id);
            stmt.setObject(2, postId);
            stmt.setObject(3, accountId);
            stmt.setString(4, network);
            stmt.setString(5, format);
            stmt.setString(6, status);
            stmt.setTimestamp(7, Timestamp.from(scheduledAt));
            stmt.setTimestamp(8, "PUBLISHED".equals(status) ? Timestamp.from(scheduledAt) : null);
            stmt.setString(9, permalink);
            stmt.setTimestamp(10, Timestamp.from(now));
            stmt.setTimestamp(11, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }

    private static void insertTask(Connection db, UUID id, UUID publicationId, String kind, String title,
            String instructions, String link, String status, Instant createdAt, Instant completedAt) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into manual_task (owner_user_id, id, publication_id, kind, title, instructions, link, status, created_at, completed_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)) {
            stmt.setObject(1, id);
            stmt.setObject(2, publicationId);
            stmt.setString(3, kind);
            stmt.setString(4, title);
            stmt.setString(5, instructions);
            stmt.setString(6, link);
            stmt.setString(7, status);
            stmt.setTimestamp(8, Timestamp.from(createdAt));
            stmt.setTimestamp(9, completedAt == null ? null : Timestamp.from(completedAt));
            stmt.executeUpdate();
        }
    }

    private static void deleteById(Connection db, String table, String column, UUID id) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement("delete from " + table + " where " + column + " = ?")) {
            stmt.setObject(1, id);
            stmt.executeUpdate();
        }
    }
}
