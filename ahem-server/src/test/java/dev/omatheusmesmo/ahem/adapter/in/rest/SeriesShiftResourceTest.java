package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
class SeriesShiftResourceTest {

    private final LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(40);

    @Test
    void aFullCalendarMovesForwardThoughMovingOneByOneWouldBeRefused() throws SQLException {
        Fixture fixture = fixture();
        String first = fixture.approved(day);
        String second = fixture.approved(day.plusDays(1));

        fixture.moveAlone(first, day.plusDays(1), 409);
        String hash = fixture.shift(day, 1, false, true, null)
                .statusCode(200)
                .body("applied", equalTo(false))
                .body("blocked", equalTo(false))
                .body("publications.id", contains(first, second))
                .body("publications.statusAfter", everyItem(equalTo("APPROVED")))
                .body("needsApproval", empty())
                .extract().path("confirmationHash");
        fixture.expect(first, "APPROVED", day);

        fixture.shift(day, 1, true, true, hash)
                .statusCode(200)
                .body("applied", equalTo(true));

        fixture.expect(first, "APPROVED", day.plusDays(1));
        fixture.expect(second, "APPROVED", day.plusDays(2));
    }

    @Test
    void aBrokenFinalStateMovesNothingAndReportsTheFindings() throws SQLException {
        Fixture fixture = fixture();
        String first = fixture.approved(day);
        String second = fixture.approved(day.plusDays(1));

        String hash = fixture.shift(day.plusDays(1), -1, false, false, null)
                .statusCode(200)
                .body("blocked", equalTo(true))
                .body("findings.rule", hasItem("MAX_PER_NETWORK_PER_DAY"))
                .body("findings.rule", hasItem("PUBLICATIONS_PER_DAY"))
                .extract().path("confirmationHash");
        fixture.shift(day.plusDays(1), -1, true, false, hash)
                .statusCode(409)
                .contentType("application/problem+json")
                .body("detail", containsString("Nothing was moved"));

        fixture.expect(first, "APPROVED", day);
        fixture.expect(second, "APPROVED", day.plusDays(1));
    }

    @Test
    void anEditorMovesApprovedPublicationsOnlyByTakingTheirApprovalBack() throws SQLException {
        Fixture fixture = fixture();
        String approved = fixture.approved(day);
        String editor = fixture.user.authorize("editor").accessToken();

        fixture.shift(editor, day, 2, false, true, null).statusCode(403);
        String hash = fixture.shift(editor, day, 2, false, false, null)
                .statusCode(200)
                .body("needsApproval", contains(approved))
                .extract().path("confirmationHash");
        fixture.shift(editor, day, 2, true, false, hash).statusCode(200);

        fixture.expect(approved, "SCHEDULED", day.plusDays(2));
    }

    @Test
    void aPlanThatChangedSinceThePreviewIsNotApplied() throws SQLException {
        Fixture fixture = fixture();
        String approved = fixture.approved(day);
        String hash = fixture.shift(day, 3, false, false, null).statusCode(200).extract().path("confirmationHash");

        fixture.shift(day, 3, true, false, null).statusCode(422);
        fixture.moveAlone(approved, day.plusDays(1), 200);
        fixture.shift(day, 3, true, false, hash)
                .statusCode(409)
                .body("type", equalTo("urn:ahem:problem:concurrent-update"));
        fixture.shift(day, 0, false, false, null).statusCode(400);

        fixture.expect(approved, "APPROVED", day.plusDays(1));
    }

    @Test
    void publicationsThatWentOutAreListedAndNotMoved() throws SQLException {
        Fixture fixture = fixture();
        String draft = fixture.draft(day);
        String published = fixture.draft(day.plusDays(1));
        String failed = fixture.draft(day.plusDays(2));
        String stuck = fixture.draft(day.plusDays(3));
        fixture.update("update publication set status = 'PUBLISHED', published_at = scheduled_at where id = ?",
                published);
        fixture.update("update publication set status = 'FAILED' where id = ?", failed);
        fixture.update("update publication set status = 'NEEDS_ATTENTION' where id = ?", stuck);

        String hash = fixture.shift(day, 10, false, false, null)
                .statusCode(200)
                .body("publications.id", contains(draft))
                .body("skipped.id", contains(published, failed, stuck))
                .body("skipped.status", containsInAnyOrder("PUBLISHED", "FAILED", "NEEDS_ATTENTION"))
                .extract().path("confirmationHash");
        fixture.shift(day, 10, true, false, hash).statusCode(200);

        fixture.expect(draft, "DRAFT", day.plusDays(10));
        fixture.expect(failed, "FAILED", day.plusDays(2));
    }

    @Test
    void theAccountCapCountsPublicationsOutsideTheSeries() throws SQLException {
        Fixture fixture = fixture(50);
        fixture.approved(day);
        for (int i = 0; i < 30; i++) {
            fixture.create(null, day.plusDays(5));
        }
        fixture.update("update publication set status = 'SCHEDULED' where status = 'DRAFT' and account_id = ?::uuid",
                fixture.account.toString());

        fixture.shift(day, 5, false, false, null)
                .statusCode(200)
                .body("blocked", equalTo(true))
                .body("findings.rule", hasItem("ACCOUNT_DAILY_CAP"));
    }

    private Fixture fixture() throws SQLException {
        return fixture(1);
    }

    private Fixture fixture(int publicationsPerDay) throws SQLException {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("publicationsPerDay", publicationsPerDay))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);
        String slug = "shift-" + UUID.randomUUID().toString().substring(0, 8);
        withBearer(token).contentType("application/json")
                .body(Map.of("slug", slug, "title", "Shifted series", "timezone", "UTC"))
                .when().post("/api/v1/series").then().statusCode(201);
        String post = withBearer(token).contentType("application/json")
                .body(Map.of("ordinal", 1, "slug", "p1", "title", "Post 1"))
                .when().post("/api/v1/series/" + slug + "/posts").then().statusCode(201).extract().path("id");
        UUID account = UUID.randomUUID();
        try (Connection db = database();
                PreparedStatement insert = db.prepareStatement(
                        "insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                                + " owner_user_id) values (?, 'X', ?, ?, 'ACTIVE', ?, ?, ?)")) {
            insert.setObject(1, account);
            insert.setString(2, "ext-" + account);
            insert.setString(3, "@" + account);
            insert.setObject(4, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(6, user.id());
            insert.executeUpdate();
        }
        return new Fixture(user, token, slug, post, account);
    }

    private static Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private static String noon(LocalDate date) {
        return date + "T12:00:00Z";
    }

    private record Fixture(TestUser user, String token, String slug, String post, UUID account) {

        String create(String postId, LocalDate date) {
            Map<String, Object> body = new HashMap<>(Map.of("accountId", account.toString(), "format", "X_THREAD",
                    "scheduledAt", noon(date),
                    "items", List.of(Map.of("position", 0, "text", "Made up text " + UUID.randomUUID()))));
            if (postId != null) {
                body.put("postId", postId);
            }
            return withBearer(token).contentType("application/json").body(body)
                    .when().post("/api/v1/publications").then().statusCode(201).extract().path("id");
        }

        String draft(LocalDate date) {
            return create(post, date);
        }

        String approved(LocalDate date) {
            String id = draft(date);
            moveAlone(id, date, 200);
            return id;
        }

        void moveAlone(String id, LocalDate date, int status) {
            Number version = withBearer(token).when().get("/api/v1/publications/" + id).then().statusCode(200)
                    .extract().path("version");
            withBearer(token).contentType("application/json")
                    .body(Map.of("scheduledAt", noon(date), "approve", true, "version", version))
                    .when().post("/api/v1/publications/" + id + "/schedule")
                    .then().statusCode(status);
        }

        ValidatableResponse shift(LocalDate from, int days, boolean apply, boolean keepApproved, String hash) {
            return shift(token, from, days, apply, keepApproved, hash);
        }

        ValidatableResponse shift(String bearer, LocalDate from, int days, boolean apply, boolean keepApproved,
                String hash) {
            Map<String, Object> body = new HashMap<>(Map.of("from", from.toString(), "byDays", days, "apply", apply,
                    "keepApproved", keepApproved));
            if (hash != null) {
                body.put("confirmationHash", hash);
            }
            return withBearer(bearer).contentType("application/json").body(body)
                    .when().post("/api/v1/series/" + slug + "/shift")
                    .then();
        }

        void expect(String id, String status, LocalDate date) {
            withBearer(token).when().get("/api/v1/publications/" + id).then().statusCode(200)
                    .body("status", equalTo(status))
                    .body("scheduledAt", equalTo(noon(date)));
        }

        void update(String sql, String id) throws SQLException {
            try (Connection db = database(); PreparedStatement statement = db.prepareStatement(sql)) {
                if (sql.contains("?::uuid")) {
                    statement.setString(1, id);
                } else {
                    statement.setObject(1, UUID.fromString(id));
                }
                statement.executeUpdate();
            }
        }
    }
}
