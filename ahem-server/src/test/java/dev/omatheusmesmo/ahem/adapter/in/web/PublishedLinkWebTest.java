package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PublishedLinkWebTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String SLOT = "2099-03-10T12:00:00Z";
    private static final String OWNER = "(select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)";

    Connection database() throws SQLException {
        Config config = ConfigProvider.getConfig();
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class),
                config.getValue("quarkus.datasource.username", String.class),
                config.getValue("quarkus.datasource.password", String.class));
    }

    @Test
    void everyScreenLinksToThePublishedPost() throws SQLException {
        String url = "https://www.linkedin.com/feed/update/urn:li:ugcPost:" + System.nanoTime();
        try (Seeded seeded = seed(url)) {
            String session = login();
            String anchor = "href=\"" + url + "\" target=\"_blank\" rel=\"noopener noreferrer\">View on LinkedIn</a>";

            assertTrue(page(session, "/ui/publication?id=" + seeded.publication).contains(anchor));
            assertTrue(page(session, "/ui/publications?series=" + seeded.slug).contains(anchor));
            assertTrue(page(session, "/ui/calendar?series=" + seeded.slug + "&month=2099-03").contains(anchor));
            assertTrue(page(session, "/ui/agenda?series=" + seeded.slug).contains(anchor));
            assertTrue(page(session, "/ui/dashboard").contains(anchor));
            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/publications/" + seeded.publication)
                    .then().statusCode(200)
                    .body("permalink", equalTo(url));
        }
    }

    @Test
    void aStoredValueOutsideTheNetworkIsNeverALink() throws SQLException {
        String url = "https://evil.example/" + UUID.randomUUID();
        try (Seeded seeded = seed(url)) {
            String session = login();

            assertFalse(page(session, "/ui/publication?id=" + seeded.publication).contains(url));
            assertFalse(page(session, "/ui/publications?series=" + seeded.slug).contains(url));
            assertFalse(page(session, "/ui/calendar?series=" + seeded.slug + "&month=2099-03").contains(url));
            assertFalse(page(session, "/ui/agenda?series=" + seeded.slug).contains(url));
            assertFalse(page(session, "/ui/agenda/markdown?series=" + seeded.slug).contains(url));
            assertFalse(page(session, "/ui/dashboard").contains(url));
            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/publications/" + seeded.publication)
                    .then().statusCode(200)
                    .body("permalink", nullValue());
        }
    }

    private Seeded seed(String permalink) throws SQLException {
        String slug = "link-" + UUID.randomUUID().toString().substring(0, 8);
        Seeded seeded = new Seeded(slug, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        Timestamp slot = Timestamp.from(Instant.parse(SLOT));
        Timestamp now = Timestamp.from(Instant.now());
        try (Connection db = database()) {
            execute(db, "insert into series (owner_user_id, id, slug, title, timezone) values (" + OWNER
                    + ", ?, ?, 'Links', 'UTC')", seeded.series, slug);
            execute(db, "insert into post (id, series_id, ordinal, slug, title) values (?, ?, 1, 'p1', 'Linked post')",
                    seeded.post, seeded.series);
            execute(db, "insert into social_account (owner_user_id, id, network, external_id, handle, display_name, "
                    + "status, created_at, updated_at) values (" + OWNER
                    + ", ?, 'LINKEDIN', ?, ?, 'Links', 'ACTIVE', ?, ?)",
                    seeded.account, "ext-" + slug, "@" + slug, now, now);
            execute(db, "insert into publication (owner_user_id, id, post_id, account_id, network, format, status, "
                    + "scheduled_at, published_at, permalink, ai_generated, version, created_at, updated_at) values ("
                    + OWNER + ", ?, ?, ?, 'LINKEDIN', 'LINKEDIN_POST', 'PUBLISHED', ?, ?, ?, false, 0, ?, ?)",
                    seeded.publication, seeded.post, seeded.account, slot, slot, permalink, now, now);
        }
        return seeded;
    }

    private static void execute(Connection db, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static String page(String session, String path) {
        return given().cookie(SESSION_COOKIE, session)
                .urlEncodingEnabled(false)
                .when().get(path)
                .then().statusCode(200)
                .extract().asString();
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    private final class Seeded implements AutoCloseable {

        private final String slug;
        private final UUID series;
        private final UUID post;
        private final UUID account;
        private final UUID publication;

        private Seeded(String slug, UUID series, UUID post, UUID account, UUID publication) {
            this.slug = slug;
            this.series = series;
            this.post = post;
            this.account = account;
            this.publication = publication;
        }

        @Override
        public void close() throws SQLException {
            try (Connection db = database()) {
                execute(db, "delete from publication where id = ?", publication);
                execute(db, "delete from social_account where id = ?", account);
                execute(db, "delete from post where id = ?", post);
                execute(db, "delete from series where id = ?", series);
            }
        }
    }
}
