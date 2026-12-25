package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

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

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

/**
 * Who may approve while scheduling over REST, over HTTP only, so that the same tests run against the packaged
 * application.
 */
@QuarkusTest
class ScheduleApprovalTest {

    private static final String CHANGED = "urn:ahem:problem:concurrent-update";
    private static final String FIRST_SLOT = "2031-06-02T09:00:00";
    private static final String SECOND_SLOT = "2031-06-02T10:00:00";

    @Test
    void schedulingNeverApprovesUnlessItIsAskedFor() throws SQLException {
        Fixture fixture = fixture();
        String editor = ApiKeys.secretWith("editor");

        for (String role : List.of("editor", "approver", "admin")) {
            UUID publication = fixture.draft(editor);

            schedule(ApiKeys.secretWith(role), publication, Map.of("scheduledAt", "2031-07-01T09:00:00Z"))
                    .statusCode(200)
                    .body("status", equalTo("SCHEDULED"))
                    .body("approvedAt", nullValue());
            assertEquals(List.of(), approvalsOf(publication), role);
        }
    }

    @Test
    void anApproverThatAsksSchedulesAndApprovesWithTheAuditTrailOfAnApproval() throws SQLException {
        Fixture fixture = fixture();
        String editor = ApiKeys.secretWith("editor");

        Map<String, String> slots = Map.of("approver", "2031-07-01T12:00:00Z", "admin", "2031-07-08T12:00:00Z");
        for (String role : List.of("approver", "admin")) {
            UUID publication = fixture.draft(editor);

            schedule(ApiKeys.secretWith(role), publication,
                    Map.of("scheduledAt", slots.get(role), "approve", true, "version", 0))
                    .statusCode(200)
                    .body("status", equalTo("APPROVED"))
                    .body("approvedAt", notNullValue());

            assertEquals(List.of("PUBLICATION_APPROVED"), approvalsOf(publication), role);
        }
    }

    @Test
    void anEditorThatAsksForApprovalIsRefusedAndNothingChanges() throws SQLException {
        Fixture fixture = fixture();
        String editor = ApiKeys.secretWith("editor");
        UUID publication = fixture.draft(editor);

        schedule(editor, publication, Map.of("scheduledAt", "2031-07-01T09:00:00Z", "approve", true, "version", 0))
                .statusCode(403)
                .contentType("application/problem+json");

        ApiKeys.withKey(editor).when().get("/api/v1/publications/" + publication)
                .then().statusCode(200)
                .body("status", equalTo("DRAFT"))
                .body("scheduledAt", nullValue());
        assertEquals(List.of(), approvalsOf(publication));
    }

    @Test
    void aRefusedCalendarCheckSchedulesNothingUntilForced() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID first = fixture.draft(approver);
        UUID second = fixture.draft(approver);
        schedule(approver, first, Map.of("localDateTime", FIRST_SLOT, "approve", true, "version", 0)).statusCode(200);

        schedule(approver, second, Map.of("localDateTime", SECOND_SLOT, "approve", true, "version", 0))
                .statusCode(409)
                .contentType("application/problem+json");

        ApiKeys.withKey(approver).when().get("/api/v1/publications/" + second)
                .then().statusCode(200)
                .body("status", equalTo("DRAFT"))
                .body("scheduledAt", nullValue());
        assertEquals(List.of(), approvalsOf(second));

        schedule(approver, second, Map.of("localDateTime", SECOND_SLOT, "approve", true, "force", true, "version", 0))
                .statusCode(200)
                .body("status", equalTo("APPROVED"));
    }

    @Test
    void anApproverMovesAnApprovedPublicationInOneRequest() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID publication = fixture.draft(approver);
        approveAt(approver, publication, "2031-09-01T09:00:00Z");

        schedule(approver, publication, Map.of("scheduledAt", "2031-09-08T09:00:00Z", "approve", true,
                "version", Versions.of(publication)))
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("scheduledAt", equalTo("2031-09-08T09:00:00Z"))
                .body("approvedAt", notNullValue());

        assertEquals(List.of("PUBLICATION_APPROVED", "PUBLICATION_APPROVED"), approvalsOf(publication));
    }

    @Test
    void anApprovedPublicationMovesOnlyForAnApproverThatAsksForTheApproval() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID publication = fixture.draft(approver);
        approveAt(approver, publication, "2031-10-06T09:00:00Z");
        long version = Versions.of(publication);

        schedule(ApiKeys.secretWith("editor"), publication,
                Map.of("scheduledAt", "2031-10-13T09:00:00Z", "approve", true, "version", version))
                .statusCode(403);
        schedule(approver, publication, Map.of("scheduledAt", "2031-10-13T09:00:00Z"))
                .statusCode(422)
                .contentType("application/problem+json");
        schedule(approver, publication,
                Map.of("scheduledAt", "2031-10-13T09:00:00Z", "approve", true, "version", version - 1))
                .statusCode(409)
                .body("type", equalTo(CHANGED));

        assertApprovedAt(publication, "2031-10-06T09:00:00Z", version);
        assertEquals(List.of("PUBLICATION_APPROVED"), approvalsOf(publication));
    }

    @Test
    void aMoveThatTheCalendarRefusesLeavesThePublicationApprovedAtItsOldTime() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID first = fixture.draft(approver);
        UUID second = fixture.draft(approver);
        approveAt(approver, first, "2031-11-03T12:00:00Z");
        approveAt(approver, second, "2031-11-10T12:00:00Z");
        long version = Versions.of(second);

        schedule(approver, second,
                Map.of("scheduledAt", "2031-11-03T13:00:00Z", "approve", true, "version", version))
                .statusCode(409)
                .contentType("application/problem+json");

        assertApprovedAt(second, "2031-11-10T12:00:00Z", version);
        assertEquals(List.of("PUBLICATION_APPROVED"), approvalsOf(second));

        schedule(approver, second, Map.of("scheduledAt", "2031-11-03T13:00:00Z", "approve", true, "force", true,
                "version", version))
                .statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("scheduledAt", equalTo("2031-11-03T13:00:00Z"));
    }

    @Test
    void aPublicationThatWasSentOrStoppedIsNotMoved() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID publication = fixture.draft(approver);
        approveAt(approver, publication, "2031-12-01T09:00:00Z");

        for (String status : List.of("PUBLISHING", "PUBLISHED", "FAILED", "NEEDS_ATTENTION", "CANCELLED")) {
            try (Connection database = database();
                    PreparedStatement update = database.prepareStatement(
                            "update publication set status = ? where id = ?")) {
                update.setString(1, status);
                update.setObject(2, publication);
                update.executeUpdate();
            }

            schedule(approver, publication, Map.of("scheduledAt", "2031-12-08T09:00:00Z", "approve", true,
                    "version", Versions.of(publication)))
                    .statusCode(422);

            ApiKeys.withKey(approver).when().get("/api/v1/publications/" + publication)
                    .then().statusCode(200)
                    .body("status", equalTo(status))
                    .body("scheduledAt", equalTo("2031-12-01T09:00:00Z"));
        }
        assertEquals(List.of("PUBLICATION_APPROVED"), approvalsOf(publication));
    }

    @Test
    void forceWithoutApproveIsAnInvalidRequest() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");

        schedule(approver, fixture.draft(approver), Map.of("localDateTime", FIRST_SLOT, "force", true))
                .statusCode(400)
                .contentType("application/problem+json");
    }

    @Test
    void anApprovalOfAVersionThatWasNotShownChangesNothing() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID publication = fixture.draft(approver);
        long shown = Versions.of(publication);
        edit(approver, publication, shown, "Changed by someone else");

        schedule(approver, publication,
                Map.of("scheduledAt", "2031-07-15T09:00:00Z", "approve", true, "version", shown))
                .statusCode(409)
                .body("type", equalTo(CHANGED));
        schedule(approver, publication, Map.of("scheduledAt", "2031-07-15T09:00:00Z", "approve", true))
                .statusCode(400);
        ApiKeys.withKey(approver).when().get("/api/v1/publications/" + publication)
                .then().statusCode(200)
                .body("status", equalTo("DRAFT"))
                .body("scheduledAt", nullValue());

        schedule(approver, publication, Map.of("scheduledAt", "2031-07-15T09:00:00Z")).statusCode(200);
        long scheduled = Versions.of(publication);
        edit(approver, publication, scheduled, "Changed again");

        ApiKeys.withKey(approver).when()
                .post("/api/v1/publications/" + publication + "/approve?version=" + scheduled)
                .then().statusCode(409).body("type", equalTo(CHANGED));
        ApiKeys.withKey(approver).when()
                .post("/api/v1/publications/" + publication + "/publish-now?version=" + scheduled)
                .then().statusCode(409).body("type", equalTo(CHANGED));
        ApiKeys.withKey(approver).when().post("/api/v1/publications/" + publication + "/approve")
                .then().statusCode(400);
        ApiKeys.withKey(approver).when().post("/api/v1/publications/" + publication + "/publish-now")
                .then().statusCode(400);
        ApiKeys.withKey(approver).when().post("/api/v1/publications/" + publication + "/retry")
                .then().statusCode(409);
        assertEquals(List.of(), approvalsOf(publication));

        ApiKeys.withKey(approver).when().post(Versions.approvePath(publication))
                .then().statusCode(200).body("status", equalTo("APPROVED"));
    }

    @Test
    void aBulkApprovalOfAnythingThatWasNotShownApprovesNothing() throws SQLException {
        Fixture fixture = fixture();
        String approver = ApiKeys.secretWith("approver");
        UUID shown = fixture.draft(approver);
        UUID changed = fixture.draft(approver);
        schedule(approver, shown, Map.of("scheduledAt", "2031-08-04T09:00:00Z")).statusCode(200);
        schedule(approver, changed, Map.of("scheduledAt", "2031-08-11T09:00:00Z")).statusCode(200);
        List<Map<String, Object>> reviewed = Versions.reviewed(shown, changed);
        edit(approver, changed, Versions.of(changed), "Changed by someone else");

        for (Map<String, Object> target : List.<Map<String, Object>> of(Map.of("ids", List.of(shown, changed)),
                Map.of("series", fixture.series()))) {
            for (List<Map<String, Object>> seen : List.of(reviewed, Versions.reviewed(shown))) {
                Map<String, Object> body = new LinkedHashMap<>(target);
                body.put("reviewed", seen);
                body.put("force", true);
                ApiKeys.asAdmin().contentType(ContentType.JSON).body(body)
                        .when().post("/api/v1/publications/approve")
                        .then().statusCode(409).body("type", equalTo(CHANGED));
            }
        }
        for (UUID publication : List.of(shown, changed)) {
            ApiKeys.withKey(approver).when().get("/api/v1/publications/" + publication)
                    .then().statusCode(200).body("status", equalTo("SCHEDULED"));
        }
    }

    private static void approveAt(String key, UUID publication, String slot) {
        schedule(key, publication, Map.of("scheduledAt", slot, "approve", true, "version", 0))
                .statusCode(200)
                .body("status", equalTo("APPROVED"));
    }

    private static void assertApprovedAt(UUID publication, String slot, long version) {
        ApiKeys.asAdmin().when().get("/api/v1/publications/" + publication)
                .then().statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("scheduledAt", equalTo(slot));
        assertEquals(version, Versions.of(publication));
    }

    private static void edit(String key, UUID publication, long version, String text) {
        ApiKeys.withKey(key)
                .header("If-Match", "\"" + version + "\"")
                .contentType(ContentType.JSON)
                .body(Map.of("items", List.of(Map.of("position", 0, "text", text))))
                .when().patch("/api/v1/publications/" + publication)
                .then().statusCode(200);
    }

    private static ValidatableResponse schedule(String key, UUID publication, Map<String, Object> body) {
        return ApiKeys.withKey(key)
                .contentType(ContentType.JSON)
                .body(body)
                .when().post("/api/v1/publications/" + publication + "/schedule")
                .then();
    }

    private static List<String> approvalsOf(UUID publication) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        return events.stream()
                .filter(event -> publication.toString().equals(event.get("target")))
                .map(event -> (String) event.get("action"))
                .toList();
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private Fixture fixture() throws SQLException {
        UUID account = UUID.randomUUID();
        try (Connection database = database();
                PreparedStatement insert = database.prepareStatement(
                        "insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                                + " owner_user_id) values (?, 'X', ?, ?, 'ACTIVE', ?, ?, ?)")) {
            insert.setObject(1, account);
            insert.setString(2, "ext-" + account);
            insert.setString(3, "@schedule-" + account.toString().substring(0, 8));
            insert.setObject(4, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            insert.setObject(6, Owners.freshAdmin());
            insert.executeUpdate();
        }
        String slug = "approve-slot-" + account.toString().substring(0, 8);
        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of("slug", slug, "title", "Schedule approval", "timezone", "America/Sao_Paulo"))
                .when().post("/api/v1/series")
                .then().statusCode(201);
        UUID post = UUID.fromString(ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of("ordinal", 1, "slug", "p1", "title", "Post 1"))
                .when().post("/api/v1/series/" + slug + "/posts")
                .then().statusCode(201)
                .extract().path("id"));
        return new Fixture(post, account, slug);
    }

    private record Fixture(UUID post, UUID account, String series) {

        UUID draft(String key) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("postId", post);
            body.put("accountId", account);
            body.put("format", "X_THREAD");
            body.put("items", List.of(Map.of("position", 0, "text", "Scheduled text")));
            return UUID.fromString(ApiKeys.withKey(key)
                    .contentType(ContentType.JSON)
                    .body(body)
                    .when().post("/api/v1/publications")
                    .then().statusCode(201)
                    .extract().path("id"));
        }
    }
}
