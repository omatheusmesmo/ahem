package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@QuarkusTest
class MetricsResourceTest {

    @Test
    void manualOverridesCollectedFieldsCsvMatchesGoldenAndCompareFlagsUnequalSizes() throws Exception {
        String slug = "metrics-" + UUID.randomUUID().toString().substring(0, 8);
        String editorKey = ApiKeys.secretWith("editor");
        String readerKey = ApiKeys.secretWith("reader");

        UUID igAccount = UUID.randomUUID();
        UUID liAccount = UUID.randomUUID();
        UUID xAccount = UUID.randomUUID();
        UUID post1 = UUID.randomUUID();
        UUID post2 = UUID.randomUUID();
        UUID post3 = UUID.randomUUID();

        ZoneId sp = ZoneId.of("America/Sao_Paulo");
        Instant pub1At = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, sp).toInstant();
        Instant li1At = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, sp).toInstant();
        Instant li2At = ZonedDateTime.of(2026, 12, 11, 9, 0, 0, 0, sp).toInstant();
        Instant li3At = ZonedDateTime.of(2026, 12, 12, 9, 0, 0, 0, sp).toInstant();

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("slug", slug, "title", "Metrics series", "timezone", "America/Sao_Paulo"))
                .when().post("/api/v1/series")
                .then().statusCode(201);

        UUID pubIg = UUID.randomUUID();
        UUID pubLi1 = UUID.randomUUID();
        UUID pubLi2 = UUID.randomUUID();
        UUID pubLi3 = UUID.randomUUID();

        try (Connection db = database()) {
            UUID seriesId = findSeriesId(db, slug);
            insertAccount(db, igAccount, "INSTAGRAM");
            insertAccount(db, liAccount, "LINKEDIN");
            insertAccount(db, xAccount, "X");
            insertPost(db, post1, seriesId, 1, "post-1", "Post 1");
            insertPost(db, post2, seriesId, 2, "post-2", "Post 2");
            insertPost(db, post3, seriesId, 3, "post-3", "Post 3");

            insertPublished(db, pubIg, post1, igAccount, "INSTAGRAM", "INSTAGRAM_CAROUSEL", pub1At);
            insertPublished(db, pubLi1, post1, liAccount, "LINKEDIN", "LINKEDIN_DOCUMENT", li1At);
            insertPublished(db, pubLi2, post2, liAccount, "LINKEDIN", "LINKEDIN_VIDEO", li2At);
            insertPublished(db, pubLi3, post3, liAccount, "LINKEDIN", "LINKEDIN_VIDEO", li3At);

            insertApiSnapshot(db, pubIg, pub1At.plusSeconds(48 * 3600L), 48, 2000L, 100L, 10L, 5L, 20L);
            insertApiSnapshot(db, pubLi1, li1At.plusSeconds(48 * 3600L), 48, 1000L, 50L, 5L, 2L, 10L);
            insertApiSnapshot(db, pubLi2, li2At.plusSeconds(48 * 3600L), 48, 1000L, 40L, 4L, 1L, 30L);
            insertApiSnapshot(db, pubLi3, li3At.plusSeconds(48 * 3600L), 48, 1000L, 60L, 6L, 3L, 50L);
        }

        ApiKeys.withKey(readerKey)
                .when().post("/api/v1/publications/" + pubIg + "/metrics/collect")
                .then().statusCode(403);

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "hoursAfterPublish", 48,
                        "saves", 50,
                        "avgWatchSeconds", new BigDecimal("12.50"),
                        "note", "strong hook, \"saved\" often"))
                .when().put("/api/v1/publications/" + pubIg + "/metrics/manual")
                .then()
                .statusCode(200)
                .body("source", equalTo("MANUAL"))
                .body("saves", equalTo(50));

        ApiKeys.withKey(readerKey)
                .when().get("/api/v1/publications/" + pubIg + "/metrics")
                .then()
                .statusCode(200)
                .body("$", hasSize(2))
                .body("[0].source", equalTo("API"))
                .body("[1].source", equalTo("MANUAL"));

        Response metricsResponse = ApiKeys.withKey(readerKey)
                .when().get("/api/v1/series/" + slug + "/metrics")
                .then()
                .statusCode(200)
                .body("series", equalTo(slug))
                .body("checkpointHours", equalTo(48))
                .body("derivedMetricsDisclosure", containsString("Ahem-computed"))
                .body("rows", hasSize(4))
                .body("rows[1].impressions", equalTo(2000))
                .body("rows[1].saves", equalTo(50))
                .extract().response();
        assertEquals(25.0, metricsResponse.jsonPath().getDouble("rows[1].savesPer1000"), 0.0001);

        Response csvResponse = ApiKeys.withKey(readerKey)
                .when().get("/api/v1/series/" + slug + "/metrics.csv")
                .then()
                .statusCode(200)
                .header("X-Ahem-Derived-Metrics", notNullValue())
                .contentType(containsString("text/csv"))
                .extract().response();

        String expectedCsv = "post,network,format,posted_at_brt,linkedin_format,impressions,likes,"
                + "comments,reposts,saves,profile_visits,follows,link_clicks,video_views,avg_watch_seconds,"
                + "saves_per_1000,notes\n"
                + "01,linkedin,carousel,2026-12-10 09:00,carousel,1000,50,5,2,10,,,,,,10.00,\n"
                + "01,instagram,carousel,2026-12-10 12:00,carousel,2000,100,10,5,50,,,,,12.50,25.00,"
                + "\"strong hook, \"\"saved\"\" often\"\n"
                + "02,linkedin,video,2026-12-11 09:00,video,1000,40,4,1,30,,,,,,30.00,\n"
                + "03,linkedin,video,2026-12-12 09:00,video,1000,60,6,3,50,,,,,,50.00,\n";
        assertEquals(expectedCsv, csvResponse.asString());

        Response compareResponse = ApiKeys.withKey(readerKey)
                .queryParam("by", "linkedin_format")
                .when().get("/api/v1/series/" + slug + "/metrics/compare")
                .then()
                .statusCode(200)
                .body("groupBy", equalTo("linkedin_format"))
                .body("unequalGroupSizes", equalTo(false))
                .body("groups", hasSize(2))
                .body("groups[0].group", equalTo("carousel"))
                .body("groups[0].count", equalTo(2))
                .body("groups[1].group", equalTo("video"))
                .body("groups[1].count", equalTo(2))
                .extract().response();
        assertEquals(17.5, compareResponse.jsonPath().getDouble("groups[0].avgSavesPer1000"), 0.0001);
        assertEquals(40.0, compareResponse.jsonPath().getDouble("groups[1].avgSavesPer1000"), 0.0001);

        UUID post4 = UUID.randomUUID();
        UUID pubLi4 = UUID.randomUUID();
        try (Connection db = database()) {
            UUID seriesId = findSeriesId(db, slug);
            insertPost(db, post4, seriesId, 4, "post-4", "Post 4");
            Instant li4At = ZonedDateTime.of(2026, 12, 13, 9, 0, 0, 0, sp).toInstant();
            insertPublished(db, pubLi4, post4, liAccount, "LINKEDIN", "LINKEDIN_VIDEO", li4At);
            insertApiSnapshot(db, pubLi4, li4At.plusSeconds(48 * 3600L), 48, 1000L, 20L, 2L, 1L, 10L);
        }

        ApiKeys.withKey(readerKey)
                .queryParam("by", "linkedin_format")
                .when().get("/api/v1/series/" + slug + "/metrics/compare")
                .then()
                .statusCode(200)
                .body("unequalGroupSizes", equalTo(true))
                .body("interpretationNote", containsString("directional"))
                .body("groups[0].count", equalTo(2))
                .body("groups[1].count", equalTo(3));

        ApiKeys.withKey(readerKey)
                .queryParam("by", "bogus")
                .when().get("/api/v1/series/" + slug + "/metrics/compare")
                .then()
                .statusCode(422)
                .contentType("application/problem+json");
    }

    private static Connection database() throws Exception {
        Config config = ConfigProvider.getConfig();
        Properties props = new Properties();
        props.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        props.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        props.setProperty("PGPASSWORD", props.getProperty("password"));
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class), props);
    }

    private static UUID findSeriesId(Connection db, String slug) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement("select id from series where slug = ?")) {
            stmt.setString(1, slug);
            try (var rs = stmt.executeQuery()) {
                rs.next();
                return (UUID) rs.getObject(1);
            }
        }
    }

    private static void insertAccount(Connection db, UUID accountId, String network) throws Exception {
        Instant now = Instant.now();
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'Metrics Test', 'ACTIVE', ?, ?)
                        """)) {
            stmt.setObject(1, accountId);
            stmt.setString(2, network);
            stmt.setString(3, network.toLowerCase() + "-" + accountId);
            stmt.setString(4, "@" + network.toLowerCase() + "-" + accountId);
            stmt.setTimestamp(5, Timestamp.from(now));
            stmt.setTimestamp(6, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }

    private static void insertPost(Connection db, UUID postId, UUID seriesId, int ordinal, String slug, String title)
            throws Exception {
        try (PreparedStatement stmt = db.prepareStatement("""
                insert into post (id, series_id, ordinal, slug, title)
                values (?, ?, ?, ?, ?)
                """)) {
            stmt.setObject(1, postId);
            stmt.setObject(2, seriesId);
            stmt.setInt(3, ordinal);
            stmt.setString(4, slug);
            stmt.setString(5, title);
            stmt.executeUpdate();
        }
    }

    private static void insertPublished(Connection db, UUID pubId, UUID postId, UUID accountId, String network,
            String format, Instant publishedAt) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at, approved_at,
                            published_at, external_id, permalink, ai_generated, version, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, ?, ?, false, 1, ?, ?)
                        """)) {
            stmt.setObject(1, pubId);
            stmt.setObject(2, postId);
            stmt.setObject(3, accountId);
            stmt.setString(4, network);
            stmt.setString(5, format);
            stmt.setTimestamp(6, Timestamp.from(publishedAt));
            stmt.setTimestamp(7, Timestamp.from(publishedAt.minusSeconds(60)));
            stmt.setTimestamp(8, Timestamp.from(publishedAt));
            stmt.setString(9, "ext-" + pubId);
            stmt.setString(10, "https://example.test/" + pubId);
            stmt.setTimestamp(11, Timestamp.from(publishedAt.minusSeconds(120)));
            stmt.setTimestamp(12, Timestamp.from(publishedAt));
            stmt.executeUpdate();
        }
    }

    private static void insertApiSnapshot(Connection db, UUID pubId, Instant capturedAt, int hours, Long impressions,
            Long likes, Long comments, Long reposts, Long saves) throws Exception {
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into metric_snapshot (owner_user_id, id, publication_id, captured_at, hours_after_publish, impressions, likes,
                            comments, reposts, saves, source)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?, ?, 'API')
                        """)) {
            stmt.setObject(1, UUID.randomUUID());
            stmt.setObject(2, pubId);
            stmt.setTimestamp(3, Timestamp.from(capturedAt));
            stmt.setInt(4, hours);
            stmt.setLong(5, impressions);
            stmt.setLong(6, likes);
            stmt.setLong(7, comments);
            stmt.setLong(8, reposts);
            stmt.setLong(9, saves);
            stmt.executeUpdate();
        }
    }
}
