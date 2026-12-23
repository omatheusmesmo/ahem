package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class SeriesAgendaResourceIT {

    DevServicesContext devServices;

    @Test
    void rendersMarkdownAgendaAndManagesTasksInPackagedApplication() throws Exception {
        String slug = "it-agenda-" + UUID.randomUUID().toString().substring(0, 8);
        UUID seriesId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID pubId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant slot = ZonedDateTime.of(2027, 9, 1, 12, 0, 0, 0, ZoneId.of("America/Sao_Paulo")).toInstant();

        try (Connection db = database()) {
            try (PreparedStatement stmt = db.prepareStatement(
                    "insert into series (owner_user_id, id, slug, title, timezone) values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?)")) {
                stmt.setObject(1, seriesId);
                stmt.setString(2, slug);
                stmt.setString(3, "IT Agenda Series");
                stmt.setString(4, "America/Sao_Paulo");
                stmt.executeUpdate();
            }
            try (PreparedStatement stmt = db.prepareStatement(
                    "insert into post (id, series_id, ordinal, slug, title) values (?, ?, 1, 'p1', 'Post One')")) {
                stmt.setObject(1, postId);
                stmt.setObject(2, seriesId);
                stmt.executeUpdate();
            }
            try (PreparedStatement stmt = db.prepareStatement(
                    """
                            insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'IT X', 'ACTIVE', ?, ?)
                            """)) {
                stmt.setObject(1, accountId);
                stmt.setString(2, "it-x-" + accountId);
                stmt.setString(3, "@it-x-" + accountId);
                stmt.setTimestamp(4, Timestamp.from(now));
                stmt.setTimestamp(5, Timestamp.from(now));
                stmt.executeUpdate();
            }
            try (PreparedStatement stmt = db.prepareStatement(
                    """
                            insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at,
                                published_at, permalink, ai_generated, version, created_at, updated_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, 'X', 'X_THREAD', 'PUBLISHED', ?, ?, 'https://x.com/it/status/1', false, 0, ?, ?)
                            """)) {
                stmt.setObject(1, pubId);
                stmt.setObject(2, postId);
                stmt.setObject(3, accountId);
                stmt.setTimestamp(4, Timestamp.from(slot));
                stmt.setTimestamp(5, Timestamp.from(slot));
                stmt.setTimestamp(6, Timestamp.from(now));
                stmt.setTimestamp(7, Timestamp.from(now));
                stmt.executeUpdate();
            }
            try (PreparedStatement stmt = db.prepareStatement(
                    """
                            insert into manual_task (owner_user_id, id, publication_id, kind, title, instructions, link, status, created_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, 'MANUAL_CHECK', 'Verify post', 'Check link preview', 'https://x.com/it/status/1', 'OPEN', ?)
                            """)) {
                stmt.setObject(1, taskId);
                stmt.setObject(2, pubId);
                stmt.setTimestamp(3, Timestamp.from(now));
                stmt.executeUpdate();
            }
        }

        try {
            String readerKey = ApiKeys.secretWith("reader");
            String editorKey = ApiKeys.secretWith("editor");

            String markdown = ApiKeys.withKey(readerKey)
                    .accept("text/markdown")
                    .queryParam("lang", "pt")
                    .when().get("/api/v1/series/" + slug + "/agenda")
                    .then()
                    .statusCode(200)
                    .contentType(containsString("text/markdown"))
                    .extract().asString();

            assertTrue(markdown.contains("# IT Agenda Series"), markdown);
            assertTrue(markdown.contains("## 2027-09-01 (quarta-feira)"), markdown);
            assertTrue(markdown.contains("- [x] 12:00 | X | X_THREAD | Post One | publicado | https://x.com/it/status/1"),
                    markdown);
            assertTrue(markdown.contains("  - [ ] Verify post: Check link preview (https://x.com/it/status/1)"), markdown);

            ApiKeys.withKey(editorKey)
                    .when().post("/api/v1/tasks/" + taskId + "/dismiss")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("DISMISSED"));
        } finally {
            try (Connection db = database()) {
                deleteById(db, "publication", "id", pubId);
                deleteById(db, "social_account", "id", accountId);
                deleteById(db, "post", "series_id", seriesId);
                deleteById(db, "series", "id", seriesId);
            }
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    private static void deleteById(Connection db, String table, String column, UUID id) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement("delete from " + table + " where " + column + " = ?")) {
            stmt.setObject(1, id);
            stmt.executeUpdate();
        }
    }
}
