package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * Creating a post from the browser, over HTTP only, so that the same tests run against the packaged application.
 * Every test signs in as a user of its own, who starts with no series and no post.
 */
@QuarkusTest
class NewPostWebTest {

    private static final Pattern COMPOSE = Pattern.compile("/ui/compose/([0-9a-f-]{36})$");

    @Test
    void aFirstPostCreatesItsSeriesAndCanBeApprovedFromTheBrowser() throws SQLException {
        TestUser owner = TestUsers.create("approver");
        String account = account(owner.id());
        Browser editor = Browser.of(owner);

        String dashboard = editor.get("/ui/dashboard");
        assertTrue(dashboard.contains("<a href=\"/ui/posts/new\">Write your first post</a>"), dashboard);

        String form = editor.get("/ui/posts/new");
        assertTrue(form.contains("name=\"seriesName\" value=\"My posts\""), form);
        assertTrue(form.contains("name=\"timezone\" value=\"America/Sao_Paulo\""), form);
        assertFalse(form.contains("<select id=\"post-series\""), form);
        assertFalse(form.contains("<script"), form);
        assertFalse(form.contains("style=\""), form);

        String postId = editor.created(fields("Olá, first post!", "2031-03-04", "", "Notas do Mês", "Europe/Lisbon"));

        String composer = editor.get("/ui/compose/" + postId);
        assertTrue(composer.contains("Compose Olá, first post!"), composer);
        assertTrue(composer.contains("notas-do-mes"), composer);
        assertFalse(editor.get("/ui/dashboard").contains("Write your first post"));

        Map<String, Object> composition = new LinkedHashMap<>();
        composition.put("revision", "");
        composition.put("body", "My first post from the browser");
        composition.put("account", account);
        composition.put("target-" + account, "true");
        composition.put("scheduledAt-" + account, "2031-03-04T09:00");
        composition.put("action", "drafts");
        String created = editor.post("/ui/compose/" + postId, composition).then().statusCode(200)
                .extract().asString();
        Matcher link = Pattern.compile("href=\"/ui/publication\\?id=([0-9a-f-]{36})\"").matcher(created);
        assertTrue(link.find(), created);
        String publication = link.group(1);

        String draft = editor.get("/ui/publication?id=" + publication);
        assertTrue(draft.contains("LinkedIn post"), draft);
        assertTrue(draft.contains("status-DRAFT\">Draft</span>"), draft);
        assertTrue(draft.contains("<dt>Scheduled</dt><dd class=\"ui-when\">2031-03-04 09:00 (Europe/Lisbon)</dd>"), draft);
        assertFalse(draft.contains("action=approve"), draft);
        assertTrue(draft.contains(">Schedule and approve</button>"), draft);
        editor.post("/ui/publication/schedule", Map.of("id", publication, "localDateTime", "2031-03-04T09:00",
                "version", version(draft)))
                .then().statusCode(303);

        String approved = editor.get("/ui/publication?id=" + publication);
        assertTrue(approved.contains("status-APPROVED\">Approved</span>"), approved);
        assertEquals(List.of("PUBLICATION_APPROVED"), approvalsOf(publication));
    }

    @Test
    void anApproverCannotApproveAVersionThePageDidNotShow() throws SQLException {
        TestUser owner = TestUsers.create("approver");
        Browser approver = Browser.of(owner);
        String publication = composedDraft(approver, account(owner.id()));
        String draft = approver.get("/ui/publication?id=" + publication);
        String stale = Long.toString(Long.parseLong(version(draft)) + 1);

        for (Map<String, Object> form : List.<Map<String, Object>> of(
                Map.of("id", publication, "localDateTime", "2031-03-04T09:00", "version", stale),
                Map.of("id", publication, "localDateTime", "2031-03-04T09:00"))) {
            String refused = approver.post("/ui/publication/schedule", form)
                    .then().statusCode(409).extract().asString();
            assertTrue(refused.contains("Someone else changed this publication"), refused);
        }

        String unchanged = approver.get("/ui/publication?id=" + publication);
        assertTrue(unchanged.contains("status-DRAFT\">Draft</span>"), unchanged);
        assertEquals(List.of(), approvalsOf(publication));
    }

    @Test
    void anEditorSchedulesAndWaitsForAnApprover() throws SQLException {
        TestUser owner = TestUsers.create("editor");
        Browser editor = Browser.of(owner);
        String publication = composedDraft(editor, account(owner.id()));
        String draft = editor.get("/ui/publication?id=" + publication);
        assertTrue(draft.contains(">Update schedule</button>"), draft);
        assertFalse(draft.contains("Schedule and approve"), draft);

        editor.post("/ui/publication/schedule", Map.of("id", publication, "localDateTime", "2031-03-04T09:00",
                "force", "true"))
                .then().statusCode(303);

        String scheduled = editor.get("/ui/publication?id=" + publication);
        assertTrue(scheduled.contains("status-SCHEDULED\">Scheduled</span>"), scheduled);
        assertFalse(scheduled.contains("action=approve"), scheduled);
        assertEquals(List.of(), approvalsOf(publication));
    }

    private static String composedDraft(Browser browser, String account) {
        String postId = browser.created(fields("To schedule", "2031-03-04", "", "Scheduling", "UTC"));
        Map<String, Object> composition = new LinkedHashMap<>();
        composition.put("revision", "");
        composition.put("body", "A post to schedule");
        composition.put("account", account);
        composition.put("target-" + account, "true");
        composition.put("action", "drafts");
        String created = browser.post("/ui/compose/" + postId, composition).then().statusCode(200)
                .extract().asString();
        Matcher link = Pattern.compile("href=\"/ui/publication\\?id=([0-9a-f-]{36})\"").matcher(created);
        assertTrue(link.find(), created);
        return link.group(1);
    }

    private static String version(String html) {
        Matcher matcher = Pattern.compile("name=\"version\" value=\"(\\d+)\"").matcher(html);
        assertTrue(matcher.find(), html);
        return matcher.group(1);
    }

    private static List<String> approvalsOf(String publication) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        return events.stream()
                .filter(event -> publication.equals(event.get("target")))
                .map(event -> (String) event.get("action"))
                .toList();
    }

    @Test
    void aSecondPostGoesIntoAnExistingSeries() {
        Browser editor = Browser.signIn("editor");
        editor.created(fields("One", "", "", "Weekly", "UTC"));

        String form = editor.get("/ui/posts/new?series=weekly&date=2031-07-09");
        assertTrue(form.contains("<option value=\"weekly\" selected>Weekly</option>"), form);
        assertTrue(form.contains("name=\"plannedDate\" value=\"2031-07-09\""), form);
        assertFalse(editor.get("/ui/posts/new?date=soon").contains("value=\"soon\""));

        String second = editor.created(fields("Two", "2031-07-09", "weekly", "", "UTC"));

        assertTrue(editor.get("/ui/compose/" + second).contains("weekly"));
        String calendar = editor.get("/ui/calendar?series=weekly&month=2031-07");
        assertTrue(calendar.contains("Compose Two"), calendar);
        assertTrue(calendar.contains("href=\"/ui/posts/new?series=weekly\""), calendar);
        assertTrue(calendar.contains("href=\"/ui/posts/new?date=2031-07-09&series=weekly\""), calendar);
        assertTrue(calendar.contains("href=\"/ui/posts/new\" class=\"ui-nav-action\""), calendar);
    }

    @Test
    void aNewSeriesWithATakenNameGetsAnotherAddress() {
        Browser editor = Browser.signIn("editor");
        editor.created(fields("One", "", "", "Weekly", "UTC"));

        String second = editor.created(fields("Two", "", "", "Weekly", "UTC"));

        assertTrue(editor.get("/ui/compose/" + second).contains("weekly-2"));
    }

    @Test
    void whatCannotBeSavedIsExplainedAndKept() {
        Browser editor = Browser.signIn("editor");

        String empty = editor.refused(fields("", "tomorrow", "", "", "UTC"));
        assertTrue(empty.contains("Title is required."), empty);
        assertTrue(empty.contains("Series name is required."), empty);
        assertTrue(empty.contains("Give the date as a date"), empty);

        String badZone = editor.refused(fields("<b>Kept</b>", "", "", "Kept series", "Mars/Olympus"));
        assertTrue(badZone.contains("Invalid IANA time zone: Mars/Olympus"), badZone);
        assertTrue(badZone.contains("value=\"&lt;b&gt;Kept&lt;/b&gt;\""), badZone);
        assertTrue(badZone.contains("value=\"Kept series\""), badZone);
        assertTrue(badZone.contains("value=\"Mars/Olympus\""), badZone);
        assertFalse(editor.get("/ui/posts/new").contains("<select id=\"post-series\""));

        String tooLong = editor.refused(fields("t".repeat(256), "", "", "Long", "UTC"));
        assertTrue(tooLong.contains("Title: at most 255 characters."), tooLong);

        editor.created(fields("One", "", "", "Weekly", "UTC"));
        String both = editor.refused(fields("Two", "", "weekly", "Other", "UTC"));
        assertTrue(both.contains("choose New series above"), both);
    }

    @Test
    void theSeriesOfAnotherUserCannotBeUsed() {
        Browser owner = Browser.signIn("editor");
        String slug = "private-" + UUID.randomUUID().toString().substring(0, 8);
        owner.created(fields("Mine", "", "", slug, "UTC"));
        Browser other = Browser.signIn("editor");

        String refused = other.refused(fields("Theirs", "", slug, "", "UTC"));

        assertTrue(refused.contains("Choose one of your series."), refused);
        assertFalse(other.get("/ui/posts/new?series=" + slug).contains("value=\"" + slug + "\""));
        assertFalse(other.get("/ui/dashboard").contains("/ui/compose/"));
    }

    @Test
    void aReaderIsRefusedAndNotOffered() {
        Browser reader = Browser.signIn("reader");

        assertFalse(reader.get("/ui/dashboard").contains("/ui/posts/new"));
        assertFalse(reader.get("/ui/calendar").contains("/ui/posts/new"));
        given().cookie(TestUsers.SESSION_COOKIE, reader.session()).get("/ui/posts/new").then().statusCode(403);
        reader.post("/ui/posts", fields("No", "", "", "No", "UTC")).then().statusCode(403);
    }

    @Test
    void aFormWithoutItsTokenCreatesNothing() {
        Browser editor = Browser.signIn("editor");

        given().redirects().follow(false)
                .cookie(TestUsers.SESSION_COOKIE, editor.session())
                .formParam("csrf-token", "forged")
                .formParam("title", "Forged")
                .formParam("series", "")
                .formParam("seriesName", "Forged")
                .formParam("timezone", "UTC")
                .post("/ui/posts")
                .then().statusCode(403);

        assertFalse(editor.get("/ui/posts/new").contains("<select id=\"post-series\""));
    }

    @Test
    void aNewSeriesKeepsTheTickedQuietDaysAndAnExistingOneRefusesThem() {
        TestUser owner = TestUsers.create("editor");
        Browser editor = Browser.of(owner);
        Map<String, Object> first = new LinkedHashMap<>(fields("Weekend off", "", "", "Calm series", "UTC"));
        first.put("quietWeekdays", List.of("SATURDAY", "SUNDAY"));

        editor.created(first);

        TestUsers.withBearer(owner.authorize("reader").accessToken()).when().get("/api/v1/series/calm-series").then()
                .statusCode(200)
                .body("quietWeekdays", contains("SATURDAY", "SUNDAY"));
        Map<String, Object> second = new LinkedHashMap<>(fields("Another", "", "calm-series", "", "UTC"));
        second.put("quietWeekdays", List.of("MONDAY"));
        String refused = editor.post("/ui/posts", second).then().statusCode(422).extract().asString();
        assertTrue(refused.contains("Quiet days are set only on a new series"), refused);
        assertTrue(refused.contains("value=\"MONDAY\" checked"), refused);
    }

    private static Map<String, Object> fields(String title, String date, String series, String name, String zone) {
        return Map.of("title", title, "plannedDate", date, "series", series, "seriesName", name, "timezone", zone);
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private String account(UUID owner) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection database = database();
                PreparedStatement insert = database.prepareStatement(
                        "insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                                + " owner_user_id) values (?, 'LINKEDIN', ?, ?, 'ACTIVE', ?, ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, "ext-" + id);
            insert.setString(3, "@new-post-" + id.toString().substring(0, 8));
            insert.setObject(4, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(6, owner);
            insert.executeUpdate();
        }
        return id.toString();
    }

    private record Browser(String session, String csrf) {

        static Browser signIn(String role) {
            return of(TestUsers.create(role));
        }

        static Browser of(TestUser user) {
            String session = user.signIn();
            return new Browser(session, TestUsers.csrfOf(session, "/ui/dashboard"));
        }

        String get(String path) {
            return given().urlEncodingEnabled(false).cookie(TestUsers.SESSION_COOKIE, session).get(path)
                    .then().statusCode(200).extract().asString();
        }

        Response post(String path, Map<String, ?> fields) {
            Map<String, Object> form = new LinkedHashMap<>(fields);
            form.put("csrf-token", csrf);
            var request = given().redirects().follow(false)
                    .cookie(TestUsers.SESSION_COOKIE, session)
                    .contentType("application/x-www-form-urlencoded; charset=UTF-8");
            form.forEach((name, value) -> {
                if (value instanceof List<?> values) {
                    request.formParam(name, values);
                } else {
                    request.formParam(name, value);
                }
            });
            return request.post(path);
        }

        String created(Map<String, Object> fields) {
            String location = post("/ui/posts", fields).then().statusCode(303).extract().header("Location");
            Matcher compose = COMPOSE.matcher(location);
            assertTrue(compose.find(), location);
            return compose.group(1);
        }

        String refused(Map<String, Object> fields) {
            ExtractableResponse<Response> response = post("/ui/posts", fields).then().extract();
            assertEquals(422, response.statusCode(), response.asString());
            return response.asString();
        }
    }
}
