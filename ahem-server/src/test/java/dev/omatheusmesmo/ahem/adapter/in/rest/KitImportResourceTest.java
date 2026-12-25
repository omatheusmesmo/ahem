package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.kit.KitFiles;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

@QuarkusTest
class KitImportResourceTest {

    @TempDir
    Path kitsDir;

    @BeforeEach
    void prepareKitsRoot() throws Exception {
        Config config = ConfigProvider.getConfig();
        Path target = Path.of(config.getValue("ahem.kits.root", String.class));
        Files.createDirectories(target);
    }

    @Test
    void importPathCreatesDraftsAndDryRunRollsBack() throws Exception {
        UUID xAccount = UUID.randomUUID();
        try (Connection db = database()) {
            insertAccount(db, xAccount);
        }

        String seriesSlug = "kit-" + UUID.randomUUID().toString().substring(0, 8);
        UUID igAccount = UUID.randomUUID();
        String xHandle = "@x-" + xAccount;
        String igHandle = "@instagram-" + igAccount;

        Path series = kitsDir.resolve(seriesSlug);
        Files.createDirectories(series);
        Files.writeString(
                series.resolve("ahem.json"),
                """
                        {
                          "series": { "slug": "%s", "title": "Kit import test", "timezone": "America/Sao_Paulo" },
                          "accounts": { "x": "%s", "instagram": "%s" }
                        }
                        """
                        .formatted(seriesSlug, xHandle, igHandle));
        Path post = series.resolve("post-01-launch");
        Path xDir = post.resolve("1-x-thread");
        Files.createDirectories(xDir);
        byte[] tail = UUID.randomUUID().toString().substring(0, 4).getBytes();
        Path image = xDir.resolve("1-post-image.png");
        Files.write(image, MediaFixtures.png(800, 800, tail));
        Files.writeString(xDir.resolve("1-post.txt"), "Launch post");

        Path instagramCarousel = post.resolve("2-instagram-carousel");
        Files.createDirectories(instagramCarousel);
        Path slide = instagramCarousel.resolve("slide-01.png");
        Files.write(slide, MediaFixtures.png(1080, 1080, tail));
        KitFiles.sha256(slide);
        Files.writeString(instagramCarousel.resolve("caption.txt"), "Carousel caption");

        Path instagramReel = post.resolve("3-instagram-reel");
        Files.createDirectories(instagramReel);
        Path reel = instagramReel.resolve("reel.mp4");
        Files.write(reel, MediaFixtures.mp4Header(1080, 1920, 1000, 60_000));
        KitFiles.sha256(reel);
        Files.writeString(instagramReel.resolve("caption.txt"), "Reel caption");

        try (Connection db = database()) {
            insertAccount(db, igAccount, "INSTAGRAM", igHandle.substring(1));
        }

        Path kitsRoot = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class));
        Path dest = kitsRoot.resolve(seriesSlug);
        copyRecursive(series, dest);

        String editorKey = ApiKeys.secretWith("editor");

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "path", seriesSlug,
                        "startDate", LocalDate.of(2028, 3, 1).toString(),
                        "dryRun", true))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created.size()", greaterThanOrEqualTo(2))
                .body("calendarFindings.rule", hasItem("MAX_PER_NETWORK_PER_DAY"));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/series/" + seriesSlug + "/posts")
                .then()
                .statusCode(404);

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "path", seriesSlug,
                        "startDate", LocalDate.of(2028, 3, 1).toString()))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created.size()", greaterThanOrEqualTo(2));

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("series", seriesSlug, "reviewed", List.of()))
                .when().post("/api/v1/publications/approve")
                .then()
                .statusCode(403);

        String pubToApprove = ApiKeys.withKey(editorKey)
                .when().get("/api/v1/series/" + seriesSlug + "/calendar")
                .then()
                .statusCode(200)
                .extract()
                .path("days[0].publicationIds[0]");

        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .queryParam("force", true)
                .when().post(Versions.approvePath(pubToApprove))
                .then()
                .statusCode(200);

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "path", seriesSlug,
                        "startDate", LocalDate.of(2028, 3, 1).toString()))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("skipped.size()", greaterThanOrEqualTo(1))
                .body("updated", not(empty()));
    }

    @Test
    void pricesAnImportedXThreadAndRestoresAMissingEstimateOnApproval() throws Exception {
        UUID xAccount = UUID.randomUUID();
        String slug = "priced-" + UUID.randomUUID().toString().substring(0, 8);
        try (Connection db = database()) {
            insertAccount(db, xAccount);
        }
        Path series = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class)).resolve(slug);
        Path thread = Files.createDirectories(series.resolve("post-01-priced/1-x-thread"));
        Files.writeString(thread.resolve("1-post.txt"), "No link in this one");
        Files.writeString(thread.resolve("2-post.txt"), "Read more at https://example.com");
        Files.writeString(series.resolve("ahem.json"), """
                {
                  "series": { "slug": "%s", "title": "Priced kit", "timezone": "UTC" },
                  "accounts": { "x": "x-%s" }
                }
                """.formatted(slug, xAccount));
        String editorKey = ApiKeys.secretWith("editor");

        String id = ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", slug, "startDate", "2028-05-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .extract().path("created[0].publicationId");

        assertEstimate(editorKey, id);

        try (Connection db = database();
                PreparedStatement stmt = db.prepareStatement(
                        "update publication set estimated_cost_usd = null where id = ?")) {
            stmt.setObject(1, UUID.fromString(id));
            assertEquals(1, stmt.executeUpdate());
        }
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .queryParam("force", true)
                .when().post(Versions.approvePath(id))
                .then()
                .statusCode(200);

        assertEstimate(editorKey, id);
    }

    private static void assertEstimate(String key, String publicationId) {
        String estimate = ApiKeys.withKey(key)
                .when().get("/api/v1/publications/" + publicationId)
                .then()
                .statusCode(200)
                .extract().jsonPath().getString("estimatedCostUsd");
        assertNotNull(estimate);
        assertEquals(0, new BigDecimal("0.215").compareTo(new BigDecimal(estimate)));
    }

    @Test
    void storesTheAudienceThatTheKitDeclaresForAYouTubePublication() throws Exception {
        UUID youTubeAccount = UUID.randomUUID();
        String slug = "audience-" + UUID.randomUUID().toString().substring(0, 8);
        try (Connection db = database()) {
            insertAccount(db, youTubeAccount, "YOUTUBE");
        }
        Path series = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class)).resolve(slug);
        Path video = Files.createDirectories(series.resolve("post-01-audience/1-youtube-short"));
        Files.writeString(video.resolve("title.txt"), "A short");
        Files.writeString(video.resolve("description.txt"), "A description");
        Files.write(video.resolve("short.mp4"),
                MediaFixtures.mp4Header(1080, 1920, 1000, 30_000));
        Files.writeString(series.resolve("ahem.json"), """
                {
                  "series": { "slug": "%s", "title": "Audience kit", "timezone": "UTC" },
                  "accounts": { "youtube": "youtube-%s" },
                  "posts": [ { "folder": "post-01-audience",
                    "publications": [ { "folder": "1-youtube-short", "madeForKids": false } ] } ]
                }
                """.formatted(slug, youTubeAccount));
        String editorKey = ApiKeys.secretWith("editor");

        String id = ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", slug, "startDate", "2028-03-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created.madeForKids", contains(false))
                .extract().path("created[0].publicationId");

        ApiKeys.withKey(editorKey)
                .when().get("/api/v1/publications/" + id)
                .then()
                .statusCode(200)
                .body("madeForKids", equalTo(false));
    }

    @Test
    void importsACompositionAsDraftsAndReportsTheSameFindingsDryOrNot() throws Exception {
        UUID xAccount = UUID.randomUUID();
        try (Connection db = database()) {
            insertAccount(db, xAccount);
        }
        String editorKey = ApiKeys.secretWith("editor");
        String tooLong = "composed-" + UUID.randomUUID().toString().substring(0, 8);
        writeComposedKit(tooLong, xAccount, "a".repeat(300));

        for (boolean dryRun : new boolean[] { true, false }) {
            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("path", tooLong, "startDate", "2028-03-01", "dryRun", dryRun))
                    .when().post("/api/v1/kits/import-path")
                    .then()
                    .statusCode(dryRun ? 200 : 422)
                    .body(dryRun ? "compositionFindings.limit" : "findings.limit", hasItem(280))
                    .body(dryRun ? "compositionFindings.found" : "findings.found", hasItem(300))
                    .body(dryRun ? "compositionFindings.postKitFolder" : "findings.postKitFolder",
                            hasItem("post-01-composed"));
        }
        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", tooLong, "startDate", "2028-03-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(422)
                .contentType("application/problem+json")
                .body("type", equalTo(ProblemType.COMPOSITION_REFUSED.uri().toString()))
                .body("title", equalTo(ProblemType.COMPOSITION_REFUSED.title()))
                .body("status", equalTo(422))
                .body("instance", equalTo("/api/v1/kits/import-path"));
        ApiKeys.withKey(editorKey)
                .when().get("/api/v1/series/" + tooLong + "/posts")
                .then()
                .statusCode(404);

        String valid = "composed-" + UUID.randomUUID().toString().substring(0, 8);
        writeComposedKit(valid, xAccount, "Short enough");
        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", valid, "startDate", "2028-03-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created.publicationKitFolder", hasItem("composition/x"))
                .body("created.format", hasItem("X_THREAD"));
        ApiKeys.withKey(editorKey)
                .queryParam("series", valid)
                .when().get("/api/v1/publications")
                .then()
                .statusCode(200)
                .body("items.status", contains("DRAFT"))
                .body("items.scheduledAt", contains("2028-03-01T12:30:00Z"));

        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", valid, "startDate", "2028-03-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created", empty())
                .body("skipped.reason", contains("unchanged"));
    }

    @Test
    void refusesARealImportWhoseCompositionCannotBeReadAndTakesItOnceFixed() throws Exception {
        UUID xAccount = UUID.randomUUID();
        try (Connection db = database()) {
            insertAccount(db, xAccount);
        }
        String editorKey = ApiKeys.secretWith("editor");
        String slug = "composed-" + UUID.randomUUID().toString().substring(0, 8);
        Path series = writeComposedKit(slug, xAccount, "unused");
        Path manifest = series.resolve("ahem.json");
        Files.writeString(manifest, Files.readString(manifest)
                .replace("\"text\": \"unused\"", "\"textFile\": \"post.md\""));

        for (boolean dryRun : new boolean[] { true, false }) {
            ApiKeys.withKey(editorKey)
                    .contentType(ContentType.JSON)
                    .body(Map.of("path", slug, "startDate", "2028-03-01", "dryRun", dryRun))
                    .when().post("/api/v1/kits/import-path")
                    .then()
                    .statusCode(dryRun ? 200 : 422)
                    .body(containsString("post-01-composed/post.md"));
        }
        ApiKeys.withKey(editorKey)
                .when().get("/api/v1/series/" + slug + "/posts")
                .then()
                .statusCode(404);

        Files.writeString(series.resolve("post-01-composed/post.md"), "Now it is here");
        ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("path", slug, "startDate", "2028-03-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(200)
                .body("created.publicationKitFolder", hasItem("composition/x"));
    }

    private Path writeComposedKit(String slug, UUID xAccount, String text) throws Exception {
        Path series = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class)).resolve(slug);
        Files.createDirectories(series.resolve("post-01-composed"));
        Files.writeString(series.resolve("ahem.json"), """
                {
                  "series": { "slug": "%s", "title": "Composed kit", "timezone": "UTC" },
                  "posts": [ { "folder": "post-01-composed", "composition": {
                    "text": "%s",
                    "targets": [ { "network": "x", "account": "x-%s", "single": true, "at": "12:30" } ]
                  } } ]
                }
                """.formatted(slug, text, xAccount));
        return series;
    }

    @Test
    void answersNotFoundForAKitPathThatIsMissingOrIsNotADirectory() throws Exception {
        String file = "file-" + UUID.randomUUID();
        Files.writeString(Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class)).resolve(file),
                "not a kit");
        String editorKey = ApiKeys.secretWith("editor");

        for (String path : List.of("missing-" + UUID.randomUUID(), file)) {
            for (boolean dryRun : new boolean[] { true, false }) {
                ApiKeys.withKey(editorKey)
                        .contentType(ContentType.JSON)
                        .body(Map.of("path", path, "startDate", "2028-01-01", "dryRun", dryRun))
                        .when().post("/api/v1/kits/import-path")
                        .then()
                        .statusCode(404)
                        .contentType("application/problem+json")
                        .body("type", equalTo(ProblemType.RESOURCE_NOT_FOUND.uri().toString()))
                        .body("title", equalTo(ProblemType.RESOURCE_NOT_FOUND.title()))
                        .body("status", equalTo(404))
                        .body("instance", equalTo("/api/v1/kits/import-path"))
                        .body("detail", equalTo("No kit folder under the kits root at " + path));
            }
        }
    }

    @Test
    void rejectsPathTraversal() {
        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of("path", "../etc/passwd", "startDate", "2028-01-01"))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(422);
    }

    private static void copyRecursive(Path source, Path dest) throws Exception {
        Files.walk(source).forEach(path -> {
            try {
                Path target = dest.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target);
                }
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    private static Connection database() throws Exception {
        Config config = ConfigProvider.getConfig();
        Properties props = new Properties();
        props.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        props.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class), props);
    }

    private static void insertAccount(Connection db, UUID accountId) throws Exception {
        insertAccount(db, accountId, "X", "x-" + accountId);
    }

    private static void insertAccount(Connection db, UUID accountId, String network) throws Exception {
        insertAccount(db, accountId, network, network.toLowerCase() + "-" + accountId);
    }

    private static void insertAccount(Connection db, UUID accountId, String network, String handleStem) throws Exception {
        Instant now = Instant.now();
        String handle = handleStem.startsWith("@") ? handleStem : "@" + handleStem;
        try (PreparedStatement stmt = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'Kit Test', 'ACTIVE', ?, ?)
                        """)) {
            stmt.setObject(1, accountId);
            stmt.setString(2, network);
            stmt.setString(3, handleStem);
            stmt.setString(4, handle);
            stmt.setTimestamp(5, Timestamp.from(now));
            stmt.setTimestamp(6, Timestamp.from(now));
            stmt.executeUpdate();
        }
    }
}
