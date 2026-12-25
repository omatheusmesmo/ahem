package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The limits of user B refuse new work of user B only.
 */
@QuarkusTest
class UserLimitsTest {

    @Test
    void theMediaLimitRefusesTheUploadThatWouldPassItAndNothingElse() {
        TestUser a = TestUsers.create("editor");
        TestUser b = TestUsers.create("editor");
        String aToken = a.authorize("editor").accessToken();
        String bToken = b.authorize("editor").accessToken();
        byte[] first = png();
        setLimits(b, Map.of("mediaBytes", first.length + 10));

        upload(bToken, first, 201);
        upload(bToken, png(), 413);
        upload(bToken, first, 200);
        upload(aToken, png(), 201);

        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + b.id() + "/usage").then().statusCode(200)
                .body("mediaBytes", equalTo(first.length))
                .body("mediaBytesLimit", equalTo(first.length + 10));
        withBearer(bToken).when().get("/api/v1/admin/users/" + a.id() + "/usage").then().statusCode(403);
    }

    @Test
    void concurrentUploadsCannotPassTheLimitTogether() {
        TestUser user = TestUsers.create("editor");
        String token = user.authorize("editor").accessToken();
        setLimits(user, Map.of("mediaBytes", png().length + 10));

        List<CompletableFuture<Integer>> uploads = List.of(png(), png(), png(), png()).stream()
                .map(bytes -> CompletableFuture.supplyAsync(() -> withBearer(token)
                        .multiPart("file", "a.png", bytes, "image/png")
                        .post("/api/v1/media").statusCode()))
                .toList();

        List<Integer> statuses = uploads.stream().map(CompletableFuture::join).sorted().toList();
        assertEquals(List.of(201, 413, 413, 413), statuses);
    }

    @Test
    void aFullDayRefusesOneMorePublicationAndKeepsTheScheduledOnes() throws SQLException {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        UUID account = insertAccount(user.id());
        setLimits(user, Map.of("publicationsPerDay", 1));
        LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(10);
        String first = draft(token, account);
        String second = draft(token, account);

        schedule(token, first, day, 200);
        schedule(token, second, day, 409);
        schedule(token, first, day, 200);
        schedule(token, second, day.plusDays(1), 200);

        setLimits(user, Map.of("publicationsPerDay", 0));
        Number version = withBearer(token).when().get("/api/v1/publications/" + first).then().statusCode(200)
                .extract().path("version");
        withBearer(token).when().post("/api/v1/publications/" + first + "/approve?version=" + version)
                .then().statusCode(200);
        withBearer(token).when().get("/api/v1/publications/" + second).then().statusCode(200)
                .body("status", equalTo("SCHEDULED"));
    }

    @Test
    void anApprovedPublicationMovesPastItsOwnSlotButNotIntoAFullDay() throws SQLException {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        UUID account = insertAccount(user.id());
        setLimits(user, Map.of("publicationsPerDay", 1));
        LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(20);
        String moved = draft(token, account);
        String other = draft(token, account);
        move(token, moved, day + "T12:00:00Z", 200);
        move(token, other, day.plusDays(1) + "T12:00:00Z", 200);

        move(token, moved, day + "T15:00:00Z", 200);
        move(token, moved, day.plusDays(2) + "T12:00:00Z", 200);
        move(token, moved, day.plusDays(1) + "T15:00:00Z", 409);

        withBearer(token).when().get("/api/v1/publications/" + moved).then().statusCode(200)
                .body("status", equalTo("APPROVED"))
                .body("scheduledAt", equalTo(day.plusDays(2) + "T12:00:00Z"));
    }

    @Test
    void limitsAboveTheInstanceMaximumAreRefused() {
        TestUser user = TestUsers.create("reader");

        ApiKeys.asAdmin().contentType("application/json").body(Map.of("accounts", 1_000_000))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(422).contentType("application/problem+json")
                .body("detail", containsString("accounts"));
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private UUID insertAccount(UUID owner) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection db = database();
                PreparedStatement account = db.prepareStatement(
                        "insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                                + " owner_user_id) values (?, 'X', ?, ?, 'ACTIVE', ?, ?, ?)")) {
            account.setObject(1, id);
            account.setString(2, "ext-" + id);
            account.setString(3, "@" + id);
            account.setObject(4, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            account.setObject(5, OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
            account.setObject(6, owner);
            account.executeUpdate();
        }
        return id;
    }

    private static byte[] png() {
        return MediaFixtures.png(16, 16, UUID.randomUUID().toString().getBytes());
    }

    private static void upload(String token, byte[] bytes, int status) {
        withBearer(token).multiPart("file", "a.png", bytes, "image/png")
                .when().post("/api/v1/media").then().statusCode(status);
    }

    private static void setLimits(TestUser user, Map<String, Object> limits) {
        ApiKeys.asAdmin().contentType("application/json").body(limits)
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);
    }

    private static String draft(String token, UUID account) {
        return withBearer(token).contentType("application/json")
                .body(Map.of("accountId", account.toString(), "format", "X_THREAD",
                        "items", List.of(Map.of("position", 0, "text", "Made up text " + UUID.randomUUID()))))
                .when().post("/api/v1/publications").then().statusCode(201).extract().path("id");
    }

    private static void move(String token, String publication, String slot, int status) {
        Number version = withBearer(token).when().get("/api/v1/publications/" + publication).then().statusCode(200)
                .extract().path("version");
        withBearer(token).contentType("application/json")
                .body(Map.of("scheduledAt", slot, "approve", true, "version", version))
                .when().post("/api/v1/publications/" + publication + "/schedule")
                .then().statusCode(status);
    }

    private static void schedule(String token, String publication, LocalDate day, int status) {
        withBearer(token).contentType("application/json")
                .body(Map.of("scheduledAt", day + "T12:00:00Z"))
                .when().post("/api/v1/publications/" + publication + "/schedule")
                .then().statusCode(status);
    }
}
