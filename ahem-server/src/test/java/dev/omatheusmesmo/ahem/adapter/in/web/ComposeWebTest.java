package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * The composer over HTTP only, so that the same tests run against the packaged application.
 */
@QuarkusTest
class ComposeWebTest {

    private static final String SESSION_COOKIE = "ahem-session";

    private String session;
    private String csrf;
    private String series;
    private String postId;
    private String x;
    private String linkedIn;

    @BeforeEach
    void seed() throws SQLException {
        session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
        csrf = WebStepUpSupport.csrfFrom(session, "/ui/calendar");
        series = "compose-" + UUID.randomUUID().toString().substring(0, 8);
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("slug", series, "title", "Compose series"))
                .post("/api/v1/series").then().statusCode(201);
        postId = ApiKeys.asAdmin().contentType("application/json")
                .body(Map.of("ordinal", 1, "slug", "p1", "title", "Composed headline"))
                .post("/api/v1/series/" + series + "/posts").then().statusCode(201).extract().path("id");
        x = account("X", "<u>@" + series);
        linkedIn = account("LINKEDIN", "@li-" + series);
    }

    @Test
    void anEmptyComposerOpensAndAPreviewWritesNothing() {
        assertTrue(page().contains("Compose Composed headline"));

        Map<String, Object> form = form("", "Short text", x);
        String previewed = submit(form, "preview");

        assertTrue(previewed.contains("10 of 280 weighted characters"), previewed);
        assertTrue(previewed.contains("Preview: X thread"), previewed);
        ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().statusCode(404);
    }

    @Test
    void longTextsAreSavedAndEverythingTypedIsEscaped() {
        String body = "<script>alert(1)</script>\r\n\r\n" + "Ação e reação. ".repeat(150);
        Map<String, Object> form = form("", body, x, linkedIn);
        form.put("title", "<b>bold</b>");
        form.put("custom-" + x, "true");
        form.put("title-" + x, "");
        form.put("text-" + x, "<script>x()</script>");
        String mediaId = upload("<i>slide.png");
        form.put("addMedia-base", mediaId);

        String saved = submit(form, "save");

        assertTrue(saved.contains("Composition saved."), saved);
        String reopened = page();
        for (String shown : List.of(saved, reopened)) {
            assertFalse(shown.contains("<script>"), shown);
            assertFalse(shown.contains("<b>bold"), shown);
            assertFalse(shown.contains("<i>slide"), shown);
            assertFalse(shown.contains("<u>@"), shown);
            assertTrue(shown.contains("&lt;script&gt;x()"), shown);
            assertTrue(shown.contains("&lt;i&gt;slide.png"), shown);
        }
        ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().statusCode(200);
        String stored = ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().extract()
                .path("body");
        assertEquals(body.replace("\r\n", "\n"), stored);
    }

    @Test
    void thePreviewOfADocumentBuiltFromSlidesShowsThemInOrder() {
        String first = upload("page-one.png");
        String second = upload("page-two.png");
        Map<String, Object> form = form("", "Text", linkedIn);
        form.put("media-base", List.of(second, first));
        form.put("format-" + linkedIn, "LINKEDIN_DOCUMENT");

        String previewed = submit(form, "preview");

        int start = previewed.indexOf("class=\"compose-preview\"");
        assertTrue(start >= 0, previewed);
        String preview = previewed.substring(start, previewed.indexOf("</section>", start));
        assertTrue(preview.indexOf("page-two.png") >= 0, preview);
        assertTrue(preview.indexOf("page-one.png") > preview.indexOf("page-two.png"), preview);
    }

    @Test
    void mediaAreReorderedAndOverridesOpenedAndDroppedWithoutSaving() {
        String first = upload("first.png");
        String second = upload("second.png");
        Map<String, Object> form = form("", "Text", x);
        form.put("media-base", List.of(first, second));

        String moved = submit(form, "up:base:" + second);
        assertEquals(List.of(second, first), listed(moved, "base"));
        assertEquals(List.of(second), listed(submit(form, "remove:base:" + first), "base"));

        String customised = submit(form, "customise:" + x);
        assertTrue(customised.contains("name=\"text-" + x + "\""), customised);
        form.put("custom-" + x, "true");
        String own = submit(form, "own-media:" + x);
        assertEquals(List.of(first, second), listed(own, x));
        form.put("ownMedia-" + x, "true");
        form.put("media-" + x, List.of(first, second));
        assertEquals(List.of(second, first), listed(submit(form, "down:" + x + ":" + first), x));

        String back = submit(form, "base:" + x);
        assertFalse(back.contains("name=\"text-" + x + "\""), back);
        ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().statusCode(404);
    }

    @Test
    void whatTheFormCannotEditSurvivesASave() {
        Map<String, Object> items = Map.of("items", List.of(Map.of("position", 0, "text", "Set over REST",
                "media", List.of())));
        ApiKeys.asAdmin().contentType("application/json")
                .body(Map.of("body", "Base", "targets", List.of(Map.of("accountId", x, "override", items,
                        "scheduledAt", "2031-05-05T10:00:42Z"))))
                .put("/api/v1/posts/" + postId + "/composition").then().statusCode(200);

        String opened = page();
        assertTrue(opened.contains("name=\"keepItems-" + x + "\""), opened);
        Map<String, Object> form = form("1", "Base changed", x);
        form.put("custom-" + x, "true");
        form.put("keepItems-" + x, "true");
        form.put("scheduledAt-" + x, "2031-05-05T07:00");
        submit(form, "save");

        ExtractableResponse<Response> stored = ApiKeys.asAdmin()
                .get("/api/v1/posts/" + postId + "/composition").then().statusCode(200).extract();
        assertEquals("Base changed", stored.path("body"));
        assertEquals("Set over REST", stored.path("targets[0].override.items[0].text"));
        assertEquals("2031-05-05T10:00:42Z", stored.path("targets[0].scheduledAt"));
    }

    @Test
    void draftsAreCreatedForTheValidAccountsOnlyWhenAskedAndOnce() {
        Map<String, Object> form = form("", "A long text. ".repeat(40), x, linkedIn);
        form.put("single-" + x, "true");

        String refused = submit(422, form, "drafts");
        assertTrue(refused.contains("Nothing was created"), refused);
        assertTrue(refused.contains("class=\"ui-alert\" role=\"alert\" tabindex=\"-1\" autofocus"), refused);
        assertTrue(refused.contains("value=\"drafts-valid\""), refused);
        assertTrue(refused.contains("name=\"revision\" value=\"1\""), refused);

        form.put("revision", "1");
        String created = submit(form, "drafts-valid");
        assertTrue(created.contains("Created (1)"), created);
        assertTrue(created.contains("Refused (1)"), created);
        String publicationId = ApiKeys.asAdmin().queryParam("series", series).get("/api/v1/publications")
                .then().statusCode(200).extract().path("items[0].id");
        assertTrue(created.contains("href=\"/ui/publication?id=" + publicationId + "\""), created);

        form.put("revision", "2");
        String again = submit(form, "drafts-valid");
        assertTrue(again.contains("Created (0)"), again);
        assertTrue(again.contains(": unchanged"), again);

        given().cookie(SESSION_COOKIE, session).get("/ui/publication?id=" + publicationId).then().statusCode(200)
                .body(containsString("/ui/compose/" + postId));
    }

    @Test
    void aStaleFormSavesNothingAndKeepsWhatWasTyped() {
        submit(form("", "First", x), "save");

        for (String revision : List.of("", "7")) {
            String stale = submit(409, form(revision, "Typed by me", x), "save");
            assertTrue(stale.contains("The composition changed since you opened this page"), stale);
            assertTrue(stale.contains("Typed by me"), stale);
            assertTrue(stale.contains("<a href=\"/ui/compose/" + postId + "\">Open the current version</a>"), stale);
        }
        assertEquals("First", ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().extract()
                .path("body"));
    }

    @Test
    void invalidFieldsAreExplainedOnThePage() {
        Map<String, Object> form = form("", "Text", x);
        form.put("title", "t".repeat(256));
        String longTitle = submit(422, form, "save");
        assertTrue(longTitle.contains("Title: must have at most 255 characters."), longTitle);

        form.put("title", "");
        form.put("custom-" + x, "true");
        form.put("title-" + x, "t".repeat(256));
        String longOverride = submit(422, form, "save");
        assertTrue(marked(longOverride, "title-" + x), longOverride);
        assertFalse(marked(longOverride, "text-" + x), longOverride);
        form.remove("custom-" + x);
        form.remove("title-" + x);

        form.put("title", "");
        form.put("scheduledAt-" + x, "tomorrow");
        String unreadable = submit(422, form, "drafts");
        assertTrue(unreadable.contains("Give the scheduled time as a date and a time"), unreadable);
        assertTrue(marked(unreadable, "scheduledAt-" + x), unreadable);
        assertTrue(unreadable.contains("name=\"target-" + x + "\" value=\"true\" checked"), unreadable);

        form.put("scheduledAt-" + x, "");
        form.put("format-" + x, "NOT_A_FORMAT");
        String unknown = submit(form, "preview");
        assertTrue(unknown.contains("Choose a format from the list."), unknown);
        assertTrue(marked(unknown, "format-" + x), unknown);
        ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().statusCode(404);
    }

    @Test
    void anUnreadableHiddenValueOrAMissingPostIsAnErrorPage() {
        Map<String, Object> form = form("not-a-number", "Text", x);
        String unreadable = submit(400, form, "save");
        assertTrue(unreadable.contains("errorId"), unreadable);

        given().cookie(SESSION_COOKIE, session).get("/ui/compose/" + UUID.randomUUID()).then()
                .statusCode(404)
                .body(containsString("errorId"));
        ApiKeys.asAdmin().get("/api/v1/posts/" + postId + "/composition").then().statusCode(404);
    }

    @Test
    void theCalendarLinksToTheComposer() {
        given().cookie(SESSION_COOKIE, session).queryParam("series", series).get("/ui/calendar").then()
                .statusCode(200)
                .body(containsString("href=\"/ui/compose/" + postId + "\""));
    }

    private String page() {
        return given().cookie(SESSION_COOKIE, session).get("/ui/compose/" + postId)
                .then().statusCode(200).extract().asString();
    }

    private Map<String, Object> form(String revision, String body, String... targets) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("csrf-token", csrf);
        form.put("revision", revision);
        form.put("body", body);
        form.put("account", List.of(targets));
        for (String target : targets) {
            form.put("target-" + target, "true");
        }
        return form;
    }

    private static boolean marked(String html, String id) {
        return Pattern.compile("id=\"" + id + "\"[^>]*aria-invalid=\"true\"").matcher(html).find();
    }

    private String submit(Map<String, Object> form, String action) {
        return submit(200, form, action);
    }

    private String submit(int status, Map<String, Object> form, String action) {
        RequestSpecification request = given().cookie(SESSION_COOKIE, session)
                .contentType("application/x-www-form-urlencoded; charset=UTF-8")
                .formParam("action", action);
        form.forEach((name, value) -> {
            if (value instanceof List<?> values) {
                request.formParam(name, values);
            } else {
                request.formParam(name, value);
            }
        });
        return request.post("/ui/compose/" + postId).then().statusCode(status).extract().asString();
    }

    private static List<String> listed(String html, String scope) {
        Matcher hidden = Pattern.compile("name=\"media-" + scope + "\" value=\"([0-9a-f-]+)\"").matcher(html);
        List<String> ids = new ArrayList<>();
        while (hidden.find()) {
            ids.add(hidden.group(1));
        }
        return ids;
    }

    private static String upload(String filename) {
        byte[] bytes = MediaFixtures.png(16, 16, UUID.randomUUID().toString().getBytes());
        return ApiKeys.asAdmin().multiPart("file", filename, bytes, "image/png")
                .post("/api/v1/media").then().statusCode(201).extract().path("id");
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private String account(String network, String handle) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection database = database();
                PreparedStatement insert = database.prepareStatement(
                        "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                                + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, network);
            insert.setString(3, "ext-" + id);
            insert.setString(4, handle);
            insert.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(6, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.executeUpdate();
        }
        return id.toString();
    }
}
