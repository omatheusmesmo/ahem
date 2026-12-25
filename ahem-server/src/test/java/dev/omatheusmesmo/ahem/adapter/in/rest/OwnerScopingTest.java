package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.support.TestUsers.csrfOf;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.media.PublicMediaToken;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Problems;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * User B tries things on user A's content. Every refusal has to look exactly like the answer for something that
 * does not exist.
 */
@QuarkusTest
class OwnerScopingTest {

    private static Actors actors;

    private Content a;

    record Actors(TestUser a, String aToken, TestUser b, String bToken) {
    }

    record Content(String slug, UUID postId, UUID accountId, UUID mediaId, String sha256, byte[] bytes,
            UUID publicationId, UUID publishedId, UUID taskId, String title) {
    }

    @BeforeEach
    void seedContentOfUserA() throws SQLException {
        if (actors == null) {
            TestUser first = TestUsers.create("approver");
            TestUser second = TestUsers.create("approver");
            actors = new Actors(first, first.authorize("approver").accessToken(), second,
                    second.authorize("approver").accessToken());
        }
        a = seed();
    }

    @Test
    void seriesAndPostsOfAnotherUserDoNotExist() {
        String missing = "missing-" + suffix();
        for (String path : List.of("", "/posts", "/agenda", "/calendar", "/metrics", "/metrics.csv",
                "/metrics/compare")) {
            assertIndistinguishable(a.slug(), missing,
                    slug -> asB().get("/api/v1/series/" + slug + path));
        }
        assertIndistinguishable(a.slug(), missing, slug -> asB().contentType("application/json")
                .body(Map.of("ordinal", 2, "slug", "p2", "title", "Intruder"))
                .post("/api/v1/series/" + slug + "/posts"));
        assertIndistinguishable(a.slug(), missing, slug -> asB().post("/api/v1/series/" + slug + "/calendar/validate"));
        assertIndistinguishable(a.slug(), missing, slug -> asB().contentType("application/json")
                .body(Map.of("startDate", "2027-01-01"))
                .post("/api/v1/series/" + slug + "/calendar/apply-default-slots"));
        assertIndistinguishable(a.slug(), missing, slug -> asB().contentType("application/json")
                .body(Map.of("quietWeekdays", List.of("SUNDAY")))
                .patch("/api/v1/series/" + slug));
        asB().queryParam("size", 100).get("/api/v1/series").then().statusCode(200)
                .body("slug", not(hasItem(a.slug())));
    }

    @Test
    void publicationsOfAnotherUserDoNotExistOnAnyVerb() {
        String base = "/api/v1/publications/";
        List<Function<String, Response>> verbs = List.of(
                id -> asB().get(base + id),
                id -> asB().header("If-Match", "0").contentType("application/json")
                        .body(Map.of("aiGenerated", true)).patch(base + id),
                id -> asB().contentType("application/json")
                        .body(Map.of("scheduledAt", future())).post(base + id + "/schedule"),
                id -> asB().post(base + id + "/approve?version=0"),
                id -> asB().post(base + id + "/unapprove"),
                id -> asB().post(base + id + "/cancel"),
                id -> asB().post(base + id + "/retry"),
                id -> asB().post(base + id + "/publish-now?version=0"),
                id -> asB().contentType("application/json")
                        .body(Map.of("ids", List.of(id), "reviewed", List.of(Map.of("id", id, "version", 0))))
                        .post("/api/v1/publications/approve"),
                id -> asB().get(base + id + "/metrics"),
                id -> asB().post(base + id + "/metrics/collect"),
                id -> asB().contentType("application/json").body(Map.of("likes", 1))
                        .put(base + id + "/metrics/manual"));
        for (Function<String, Response> verb : verbs) {
            assertIndistinguishable(a.publicationId().toString(), UUID.randomUUID().toString(), verb);
        }
        assertIndistinguishable(a.publishedId().toString(), UUID.randomUUID().toString(),
                id -> asB().get(base + id + "/metrics"));
        asB().queryParam("size", 100).get("/api/v1/publications").then().statusCode(200)
                .body("items.id", not(hasItem(a.publicationId().toString())));
        asB().queryParam("series", a.slug()).get("/api/v1/publications").then().statusCode(200)
                .body("items", empty());
        asA().get(base + a.publicationId()).then().statusCode(200).body("status",
                equalTo("SCHEDULED"));
    }

    @Test
    void theReviewViewPagesTheSingleReadsAndOnlyOfTheOwner() throws SQLException {
        insertStep(a.publishedId());

        List<Map<String, Object>> reviewed = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 2; page++) {
            RequestSpecification request = asA().queryParam("view", "review").queryParam("series", a.slug())
                    .queryParam("size", 1);
            if (cursor != null) {
                request.queryParam("cursor", cursor);
            }
            JsonPath answer = request.get("/api/v1/publications").then().statusCode(200).extract().jsonPath();
            reviewed.addAll(answer.getList("items"));
            cursor = answer.getString("nextCursor");
        }

        assertNull(cursor);
        assertEquals(Set.of(a.publicationId().toString(), a.publishedId().toString()),
                reviewed.stream().map(item -> item.get("id")).collect(Collectors.toSet()));
        for (Map<String, Object> item : reviewed) {
            assertEquals(asA().get("/api/v1/publications/" + item.get("id")).then().statusCode(200)
                    .extract().jsonPath().getMap("$"), item);
        }
        asA().queryParam("series", a.slug()).get("/api/v1/publications").then().statusCode(200)
                .body("items.steps.flatten()", empty());
        asB().queryParam("view", "review").queryParam("series", a.slug()).get("/api/v1/publications")
                .then().statusCode(200).body("items", empty());
        asB().queryParam("view", "review").get("/api/v1/publications").then().statusCode(200)
                .body("items.id", not(hasItem(a.publicationId().toString())));
    }

    @Test
    void theReviewViewRefusesALargerPageAndAnUnknownView() {
        asA().queryParam("view", "review").queryParam("size", 20).get("/api/v1/publications")
                .then().statusCode(200);
        asA().queryParam("view", "review").queryParam("size", 21).get("/api/v1/publications")
                .then().statusCode(400).contentType("application/problem+json")
                .body("detail", containsString("at most 20"));
        asA().queryParam("view", "everything").get("/api/v1/publications")
                .then().statusCode(400).contentType("application/problem+json");
        asA().queryParam("size", 21).get("/api/v1/publications").then().statusCode(200);
    }

    private void insertStep(UUID publicationId) throws SQLException {
        try (Connection db = database();
                PreparedStatement step = db.prepareStatement(
                        "insert into publication_step (id, publication_id, position, action, status, updated_at)"
                                + " values (?, ?, 0, 'POST', 'DONE', ?)")) {
            step.setObject(1, UUID.randomUUID());
            step.setObject(2, publicationId);
            step.setObject(3, OffsetDateTime.ofInstant(Instant.parse("2027-01-10T12:00:00Z"), ZoneOffset.UTC));
            step.executeUpdate();
        }
    }

    @Test
    void tasksOfAnotherUserDoNotExist() {
        for (String action : List.of("/complete", "/dismiss")) {
            assertIndistinguishable(a.taskId().toString(), UUID.randomUUID().toString(),
                    id -> asB().post("/api/v1/tasks/" + id + action));
        }
        asB().queryParam("size", 100).get("/api/v1/tasks").then().statusCode(200)
                .body("id", not(hasItem(a.taskId().toString())));
        asA().queryParam("size", 100).queryParam("status", "OPEN").queryParam("series", a.slug()).get("/api/v1/tasks")
                .then().statusCode(200).body("id", hasItem(a.taskId().toString()));
    }

    @Test
    void mediaOfAnotherUserDoesNotExist() {
        String id = a.mediaId().toString();
        String missing = UUID.randomUUID().toString();
        assertIndistinguishable(id, missing, media -> asB().get("/api/v1/media/" + media));
        assertIndistinguishable(id, missing, media -> asB().get("/api/v1/media/" + media + "/content"));
        asB().head("/api/v1/media/" + id + "/content").then().statusCode(404);
        assertIndistinguishable(id, missing, media -> asB().post("/api/v1/media/" + media + "/variants/jpeg"));
        assertIndistinguishable(id, missing, media -> asB().delete("/api/v1/media/" + media));
        assertIndistinguishable(a.sha256(), "0".repeat(64),
                sha -> asB().queryParam("sha256", sha).get("/api/v1/media"));
        asB().queryParam("size", 100).get("/api/v1/media/list").then().statusCode(200).body("id", not(hasItem(id)));
    }

    @Test
    void accountsOfAnotherUserDoNotExist() throws SQLException {
        String id = a.accountId().toString();
        String missing = UUID.randomUUID().toString();
        assertIndistinguishable(id, missing, account -> asB().get("/api/v1/accounts/" + account));
        assertIndistinguishable(id, missing,
                account -> ApiKeys.asAdmin().get("/api/v1/accounts/" + account));
        assertIndistinguishable(id, missing,
                account -> ApiKeys.asAdmin().delete("/api/v1/accounts/" + account));
        assertIndistinguishable(id, missing, account -> asB().contentType("application/json")
                .body(publication(null, UUID.fromString(account), null)).post("/api/v1/publications"));
        for (String path : List.of("/api/v1/accounts", "/api/v1/accounts/health")) {
            asB().queryParam("size", 100).get(path).then().statusCode(200).body(not(containsString(id)));
        }
        given().cookie(SESSION_COOKIE, actors.b().signIn()).get("/ui/accounts").then().statusCode(200)
                .body(not(containsString(id)));
        asA().get("/api/v1/accounts/" + id).then().statusCode(200).body("handle", equalTo("@" + id));
    }

    @Test
    void theSameBytesOfTwoUsersAreTwoAssets() {
        String other = upload(actors.bToken(), a.bytes(), 201);

        assertNotEquals(a.mediaId().toString(), other);
        for (TestUser user : List.of(actors.a(), actors.b())) {
            assertTrue(Files.isRegularFile(
                    SecurityTestResource.mediaRoot().resolve(MediaStore.ownerPath(user.id(), a.sha256()))));
        }
        asB().delete("/api/v1/media/" + other).then().statusCode(204);
        assertArrayEquals(a.bytes(),
                asA().get("/api/v1/media/" + a.mediaId() + "/content").then().statusCode(200).extract().asByteArray());
    }

    @Test
    void aPublicMediaLinkOnlyOpensTheFileOfItsOwnOwner() throws SQLException {
        String other = upload(actors.bToken(), MediaFixtures.png(16, 16, suffix().getBytes()), 201);
        setStatus(a.publicationId(), "PUBLISHING");
        try {
            given().get(publicLink(actors.a().id(), a.mediaId())).then().statusCode(200);
            given().get(publicLink(actors.b().id(), a.mediaId())).then().statusCode(404);
            given().get(publicLink(actors.a().id(), UUID.fromString(other))).then().statusCode(404);
            given().get(publicLink(actors.b().id(), UUID.fromString(other))).then().statusCode(404);
        } finally {
            setStatus(a.publicationId(), "CANCELLED");
        }
    }

    private String publicLink(UUID ownerId, UUID mediaId) {
        return "/public/media/" + PublicMediaToken.sign(SecurityTestResource.PUBLIC_MEDIA_SIGNING_KEY, ownerId,
                mediaId, a.publicationId(), Instant.now().plusSeconds(300), null) + "/a.png";
    }

    private void setStatus(UUID publicationId, String status) throws SQLException {
        try (Connection db = database();
                PreparedStatement update = db.prepareStatement("update publication set status = ? where id = ?")) {
            update.setString(1, status);
            update.setObject(2, publicationId);
            update.executeUpdate();
        }
    }

    @Test
    void anotherUserCannotPointAPublicationAtThePostOrMediaOfUserA() throws SQLException {
        UUID ownAccount = accountOfB();
        assertIndistinguishable(a.postId().toString(), UUID.randomUUID().toString(),
                post -> asB().contentType("application/json").body(publication(post, ownAccount, null))
                        .post("/api/v1/publications"));
        assertIndistinguishable(a.mediaId().toString(), UUID.randomUUID().toString(),
                media -> asB().contentType("application/json").body(publication(null, ownAccount, media))
                        .post("/api/v1/publications"));
        String own = asB().contentType("application/json").body(publication(null, ownAccount, null))
                .post("/api/v1/publications").then().statusCode(201).extract().path("id");
        assertIndistinguishable(a.mediaId().toString(), UUID.randomUUID().toString(),
                media -> asB().header("If-Match", "0").contentType("application/json")
                        .body(Map.of("items", List.of(item(media))))
                        .patch("/api/v1/publications/" + own));
    }

    @Test
    void compositionsFollowTheOwnerOfTheirPost() throws SQLException {
        String base = "/api/v1/posts/";
        Map<String, Object> body = Map.of("body", "Text", "targets", List.of(Map.of("accountId", a.accountId())));
        asA().contentType("application/json").body(body).put(base + a.postId() + "/composition")
                .then().statusCode(200);
        List<Function<String, Response>> verbs = List.of(
                post -> asB().get(base + post + "/composition"),
                post -> asB().contentType("application/json").body(body).put(base + post + "/composition"),
                post -> asB().contentType("application/json").body(body).post(base + post + "/composition/preview"),
                post -> asB().contentType("application/json").body(Map.of())
                        .post(base + post + "/composition/apply"));
        for (Function<String, Response> verb : verbs) {
            assertIndistinguishable(a.postId().toString(), UUID.randomUUID().toString(), verb);
        }

        asB().contentType("application/json").body(Map.of("slug", a.slug(), "title", "Mine"))
                .post("/api/v1/series").then().statusCode(201);
        String own = asB().contentType("application/json").body(Map.of("ordinal", 1, "slug", "p1", "title", "Mine"))
                .post(base.replace("posts/", "series/") + a.slug() + "/posts").then().statusCode(201).extract()
                .path("id");
        UUID accountOfB = accountOfB();
        for (String path : List.of("/composition", "/composition/preview")) {
            assertIndistinguishable(a.mediaId().toString(), UUID.randomUUID().toString(), media -> {
                RequestSpecification request = asB().contentType("application/json")
                        .body(Map.of("body", "Text", "targets", List.of(Map.of("accountId", accountOfB,
                                "override", Map.of("media", List.of(media))))));
                return path.endsWith("preview") ? request.post(base + own + path) : request.put(base + own + path);
            });
        }
        asA().get(base + a.postId() + "/composition").then().statusCode(200).body("revision", equalTo(1));
    }

    @Test
    void theSameSlugBelongsToBothUsersAndKitImportNeverTouchesTheOther() throws SQLException {
        UUID ownAccount = accountOfB();
        asB().contentType("application/json").body(Map.of("slug", a.slug(), "title", "Mine"))
                .post("/api/v1/series").then().statusCode(201);
        asB().get("/api/v1/series/" + a.slug()).then().statusCode(200).body("title",
                equalTo("Mine"));
        asA().get("/api/v1/series/" + a.slug()).then().statusCode(200).body("title",
                equalTo("Series of A"));

        Map<String, Object> media = Map.of("sha256", a.sha256(), "fileName", "a.png");
        Map<String, Object> descriptor = Map.of(
                "series", Map.of("slug", a.slug(), "title", "Series of A"),
                "accounts", List.of(Map.of("network", "x", "handle", "@" + ownAccount)),
                "posts", List.of(Map.of("kitFolder", "01", "ordinal", 1, "slug", "p1", "title", "Kit",
                        "publications", List.of(Map.of("kitFolder", "x", "format", "X_THREAD", "items",
                                List.of(Map.of("position", 0, "text", "Kit", "media", List.of(media))))))));
        asB().contentType("application/json")
                .body(Map.of("descriptor", descriptor, "startDate", "2027-03-01", "dryRun", true))
                .post("/api/v1/kits/import")
                .then().statusCode(422).body("detail", containsString("is not uploaded yet"));
    }

    @Test
    void onlyTheInstanceAdministratorImportsFromTheKitDirectory() {
        for (String path : List.of("anything", "../../etc", "/etc")) {
            asB().contentType("application/json").body(Map.of("path", path, "startDate", "2027-03-01"))
                    .post("/api/v1/kits/import-path").then().statusCode(403);
        }
        for (String path : List.of("../../etc", "/etc", "..\\..\\etc")) {
            ApiKeys.asAdmin().contentType("application/json").body(Map.of("path", path, "startDate", "2027-03-01"))
                    .post("/api/v1/kits/import-path").then().statusCode(422)
                    .body("detail", containsString("escapes the kits root"));
        }
    }

    @Test
    void theInstanceAdministratorSeesOnlyOwnContent() {
        String missing = UUID.randomUUID().toString();
        assertIndistinguishable(a.publicationId().toString(), missing,
                id -> ApiKeys.asAdmin().get("/api/v1/publications/" + id));
        assertIndistinguishable(a.mediaId().toString(), missing,
                id -> ApiKeys.asAdmin().get("/api/v1/media/" + id));
        ApiKeys.asAdmin().get("/api/v1/series/" + a.slug()).then().statusCode(404);
    }

    @Test
    void webPagesShowNothingOfAnotherUser() {
        String session = actors.b().signIn();
        for (String path : List.of("/ui/publications", "/ui/tasks", "/ui/dashboard", "/ui/agenda", "/ui/calendar",
                "/ui/metrics")) {
            given().cookie(SESSION_COOKIE, session).get(path).then().statusCode(200)
                    .body(not(containsString(a.title())))
                    .body(not(containsString(a.slug())));
        }
        for (String path : List.of("/ui/publication?id=" + a.publicationId(),
                "/ui/publication/edit?id=" + a.publicationId(),
                "/ui/media/" + a.mediaId() + "/content",
                "/ui/compose/" + a.postId(),
                "/ui/agenda?series=" + a.slug(),
                "/ui/calendar?series=" + a.slug(),
                "/ui/metrics?series=" + a.slug(),
                "/ui/metrics/csv?series=" + a.slug())) {
            given().cookie(SESSION_COOKIE, session).get(path).then().statusCode(404);
        }
        given().cookie(SESSION_COOKIE, session).get("/ui/publications/bulk-confirm?id=" + a.publicationId())
                .then().body(not(containsString(a.title())));
        given().cookie(SESSION_COOKIE, session).get("/ui/import").then().statusCode(403);

        String csrf = csrfOf(session, "/ui/security");
        given().redirects().follow(false).cookie(SESSION_COOKIE, session).formParam("csrf-token", csrf)
                .formParam("id", a.publicationId().toString()).formParam("action", "cancel")
                .post("/ui/publication").then().statusCode(404);
        given().redirects().follow(false).cookie(SESSION_COOKIE, session).formParam("csrf-token", csrf)
                .formParam("id", a.publicationId().toString()).formParam("localDateTime", "2028-01-01T10:00")
                .post("/ui/calendar/reschedule").then().statusCode(404);
        given().redirects().follow(false).cookie(SESSION_COOKIE, session).formParam("csrf-token", csrf)
                .post("/ui/tasks/" + a.taskId() + "/complete").then().statusCode(404);
        asA().get("/api/v1/publications/" + a.publicationId()).then().statusCode(200)
                .body("status", equalTo("SCHEDULED"));
        assertEquals(200, given().cookie(SESSION_COOKIE, actors.a().signIn())
                .get("/ui/publication?id=" + a.publicationId()).statusCode());
    }

    @Test
    void aSeriesWithTheSameSlugShowsAndChangesNothingOfTheOtherUser() {
        asB().contentType("application/json").body(Map.of("slug", a.slug(), "title", "Series of B"))
                .post("/api/v1/series").then().statusCode(201);
        String series = "/api/v1/series/" + a.slug();
        List<String> secrets = List.of(a.publicationId().toString(), a.publishedId().toString(),
                a.taskId().toString(), a.postId().toString(), a.title());

        for (String path : List.of(series + "/agenda", series + "/calendar", series + "/metrics",
                series + "/metrics.csv", series + "/metrics/compare", "/api/v1/publications?series=" + a.slug(),
                "/api/v1/tasks?series=" + a.slug())) {
            String body = asB().get(path).then().statusCode(200).extract().asString();
            secrets.forEach(secret -> assertFalse(body.contains(secret), path + " shows " + secret));
        }
        asB().header("X-Ahem-Totp", actors.b().freshCode()).contentType("application/json")
                .body(Map.of("series", a.slug(), "reviewed", List.of()))
                .post("/api/v1/publications/approve").then().statusCode(200).body("count", equalTo(0));
        asA().get("/api/v1/publications/" + a.publicationId()).then().statusCode(200)
                .body("status", equalTo("SCHEDULED"));
    }

    @Test
    void webFormsCannotChangeTheRowsOfAnotherUser() {
        String session = actors.b().signIn();
        String csrf = csrfOf(session, "/ui/security");
        Function<Map<String, String>, Function<String, Response>> form = fields -> path -> {
            RequestSpecification request = given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                    .formParam("csrf-token", csrf);
            fields.forEach(request::formParam);
            return request.post(path);
        };
        String publication = a.publicationId().toString();
        String published = a.publishedId().toString();
        String task = a.taskId().toString();
        String missing = UUID.randomUUID().toString();

        for (String action : List.of("/collect", "/manual")) {
            assertIndistinguishable(published, missing,
                    id -> form.apply(Map.of("likes", "99")).apply("/ui/metrics/" + id + action));
        }
        for (String action : List.of("/complete", "/dismiss", "/metrics")) {
            assertIndistinguishable(task, missing,
                    id -> form.apply(Map.of("likes", "99")).apply("/ui/tasks/" + id + action));
        }
        assertIndistinguishable(publication, missing,
                id -> form.apply(Map.of("id", id, "version", "0")).apply("/ui/publication/edit"));
        assertIndistinguishable(publication, missing,
                id -> form.apply(Map.of("id", id, "localDateTime", "2028-01-01T10:00"))
                        .apply("/ui/publication/schedule"));
        assertIndistinguishable(publication, missing,
                id -> form.apply(Map.of("id", id)).apply("/ui/publications/bulk-approve"));
        for (String action : List.of("preview", "save", "drafts")) {
            assertIndistinguishable(a.postId().toString(), missing,
                    id -> form.apply(Map.of("action", action, "body", "Intruder")).apply("/ui/compose/" + id));
        }
        String own = composeTargetPost();
        assertIndistinguishable(a.mediaId().toString(), missing, media -> form
                .apply(Map.of("action", "save", "body", "Text", "addMedia-base", media))
                .apply("/ui/compose/" + own));

        asA().get("/api/v1/publications/" + publication).then().statusCode(200)
                .body("status", equalTo("SCHEDULED"));
        asA().get("/api/v1/publications/" + published + "/metrics").then().statusCode(200)
                .body("likes", equalTo(List.of(3)));
        asA().queryParam("status", "OPEN").queryParam("series", a.slug()).get("/api/v1/tasks").then()
                .statusCode(200).body("id", hasItem(task));
    }

    private String composeTargetPost() {
        String slug = "compose-of-b-" + suffix();
        asB().contentType("application/json").body(Map.of("slug", slug, "title", "Series of B"))
                .post("/api/v1/series").then().statusCode(201);
        return asB().contentType("application/json").body(Map.of("ordinal", 1, "slug", "p1", "title", "Mine"))
                .post("/api/v1/series/" + slug + "/posts").then().statusCode(201).extract().path("id");
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private Content seed() throws SQLException {
        String slug = "owned-by-a-" + suffix();
        String title = "Headline of A " + suffix();
        asA().contentType("application/json").body(Map.of("slug", slug, "title", "Series of A"))
                .post("/api/v1/series").then().statusCode(201);
        UUID postId = UUID.fromString(asA().contentType("application/json")
                .body(Map.of("ordinal", 1, "slug", "p1", "title", title, "plannedDate", "2027-02-01"))
                .post("/api/v1/series/" + slug + "/posts").then().statusCode(201).extract().path("id"));
        UUID accountId = UUID.randomUUID();
        insertAccount(actors.a().id(), accountId);
        byte[] bytes = MediaFixtures.png(16, 16, UUID.randomUUID().toString().getBytes());
        String mediaId = upload(actors.aToken(), bytes, 201);
        String sha256 = asA().get("/api/v1/media/" + mediaId).then().statusCode(200).extract().path("sha256");
        String publicationId = asA().contentType("application/json")
                .body(publication(postId.toString(), accountId, mediaId))
                .post("/api/v1/publications").then().statusCode(201).extract().path("id");
        asA().contentType("application/json").body(Map.of("scheduledAt", future()))
                .post("/api/v1/publications/" + publicationId + "/schedule").then().statusCode(200);
        String published = asA().contentType("application/json").body(publication(postId.toString(), accountId, null))
                .post("/api/v1/publications").then().statusCode(201).extract().path("id");
        UUID taskId = UUID.randomUUID();
        try (Connection db = database()) {
            try (PreparedStatement update = db.prepareStatement(
                    "update publication set status = 'PUBLISHED', published_at = now() where id = ?")) {
                update.setObject(1, UUID.fromString(published));
                update.executeUpdate();
            }
            try (PreparedStatement task = db.prepareStatement(
                    "insert into manual_task (id, owner_user_id, publication_id, kind, title, instructions, status,"
                            + " created_at) values (?, ?, ?, 'MANUAL_CHECK', ?, 'Check', 'OPEN', now())")) {
                task.setObject(1, taskId);
                task.setObject(2, actors.a().id());
                task.setObject(3, UUID.fromString(published));
                task.setString(4, "Task " + title);
                task.executeUpdate();
            }
        }
        asA().contentType("application/json").body(Map.of("likes", 3))
                .put("/api/v1/publications/" + published + "/metrics/manual").then().statusCode(200);
        return new Content(slug, postId, accountId, UUID.fromString(mediaId), sha256, bytes,
                UUID.fromString(publicationId), UUID.fromString(published), taskId, title);
    }

    private UUID accountOfB() throws SQLException {
        UUID accountId = UUID.randomUUID();
        insertAccount(actors.b().id(), accountId);
        return accountId;
    }

    private void insertAccount(UUID ownerId, UUID accountId) throws SQLException {
        try (Connection db = database();
                PreparedStatement account = db.prepareStatement(
                        "insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                                + " owner_user_id) values (?, 'X', ?, ?, 'ACTIVE', ?, ?, ?)")) {
            account.setObject(1, accountId);
            account.setString(2, "ext-" + accountId);
            account.setString(3, "@" + accountId);
            account.setObject(4, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            account.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            account.setObject(6, ownerId);
            account.executeUpdate();
        }
    }

    private static Map<String, Object> publication(String postId, UUID accountId, String mediaId) {
        Map<String, Object> body = new HashMap<>();
        body.put("postId", postId);
        body.put("accountId", accountId.toString());
        body.put("format", "X_THREAD");
        body.put("items", List.of(item(mediaId)));
        return body;
    }

    private static Map<String, Object> item(String mediaId) {
        List<Map<String, Object>> media = mediaId == null ? List.of()
                : List.of(Map.of("mediaAssetId", mediaId, "position", 0, "role", "PRIMARY"));
        return Map.of("position", 0, "text", "Text of the post", "media", media);
    }

    private static String upload(String token, byte[] bytes, int status) {
        return withBearer(token).multiPart("file", "a.png", bytes, "image/png")
                .post("/api/v1/media").then().statusCode(status).extract().path("id");
    }

    private static void assertIndistinguishable(String other, String missing, Function<String, Response> request) {
        Response foreign = request.apply(other);
        Response unknown = request.apply(missing);
        assertEquals(404, unknown.statusCode(), unknown.asString());
        assertEquals(404, foreign.statusCode(), foreign.asString());
        assertEquals(Problems.withoutErrorId(unknown.asString().replace(missing, "ID")),
                Problems.withoutErrorId(foreign.asString().replace(other, "ID")));
    }

    private static RequestSpecification asA() {
        return withBearer(actors.aToken());
    }

    private static RequestSpecification asB() {
        return withBearer(actors.bToken());
    }

    private static String future() {
        return "2031-05-05T10:00:00Z";
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
