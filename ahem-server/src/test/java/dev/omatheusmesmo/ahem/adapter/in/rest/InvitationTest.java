package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Problems;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.Invitation;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class InvitationTest {

    @Test
    void anInvitationWorksOnceAndCreatesTheRoleThatWasChosen() {
        String email = newEmail();
        Invitation invitation = TestUsers.invite(email, "editor");
        TestUser user = TestUsers.accept(invitation.token(), newName(), email);

        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id())
                .then().statusCode(200)
                .body("email", equalTo(email))
                .body("roleCeiling", equalTo("editor"))
                .body("instanceRole", equalTo("USER"))
                .body("status", equalTo("ACTIVE"));
        page(invitation.token()).then().statusCode(404);
        TestUsers.chooseAccount(invitation.token(), newName(), "a-second-long-test-only-passphrase")
                .response().then().statusCode(404);
    }

    @Test
    void noAccountExistsBeforeTheSecondFactorIsConfirmed() {
        String email = newEmail();
        Invitation invitation = TestUsers.invite(email, "reader");
        String username = newName();
        ExtractableResponse<Response> enrolment = TestUsers.chooseAccount(invitation.token(), username,
                "a-long-test-only-passphrase-for-pending");
        assertEquals(200, enrolment.statusCode());

        given().cookie(TestUsers.PENDING_COOKIE, enrolment.cookie(TestUsers.PENDING_COOKIE))
                .formParam("token", invitation.token())
                .formParam("code", "000000")
                .when().post("/ui/invitation/confirm")
                .then().statusCode(200)
                .body(containsString("did not match"))
                .body(containsString("SHA-256"));

        ApiKeys.asAdmin().when().get("/api/v1/admin/users?size=100")
                .then().statusCode(200).body("username", not(hasItem(username)));
        page(invitation.token()).then().statusCode(200);
    }

    @Test
    void unknownUsedRevokedAndExpiredTokensAnswerTheSamePage() throws SQLException {
        String usedEmail = newEmail();
        String used = TestUsers.invite(usedEmail, "reader").token();
        TestUsers.accept(used, newName(), usedEmail);
        Invitation revoked = TestUsers.invite(newEmail(), "reader");
        ApiKeys.asAdmin().when().delete("/api/v1/admin/invitations/" + revoked.id()).then().statusCode(204);
        Invitation expired = TestUsers.invite(newEmail(), "reader");
        execute("update user_invitation set expires_at = now() - interval '1 minute' where id = '" + expired.id()
                + "'");
        String unknown = "ahmi_" + UUID.randomUUID();

        String expected = Problems.withoutErrorId(page(unknown).then().statusCode(404).extract().asString());
        for (String token : List.of(used, revoked.token(), expired.token())) {
            assertEquals(expected,
                    Problems.withoutErrorId(page(token).then().statusCode(404).extract().asString()));
        }
        TestUsers.chooseAccount(expired.token(), newName(), "a-long-test-only-passphrase-expired")
                .response().then().statusCode(404);
    }

    @Test
    void theTokenIsNeitherStoredNorAuditedNorLogged() throws SQLException {
        CapturingHandler handler = new CapturingHandler();
        Logger root = Logger.getLogger("");
        root.addHandler(handler);
        String email = newEmail();
        Invitation invitation;
        TestUser user;
        try {
            invitation = TestUsers.invite(email, "reader");
            page(invitation.token()).then().statusCode(200);
            user = TestUsers.accept(invitation.token(), newName(), email);
        } finally {
            root.removeHandler(handler);
        }

        try (Connection db = database();
                PreparedStatement query = db
                        .prepareStatement("select row_to_json(i)::text, token_hash from user_invitation i where id = ?")) {
            query.setObject(1, invitation.id());
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertFalse(rows.getString(1).contains(invitation.token()));
                assertEquals(sha256(invitation.token()), rows.getString(2));
            }
        }
        String audit = ApiKeys.asAdmin().when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200).extract().asString();
        assertFalse(audit.contains(invitation.token()));
        assertFalse(audit.contains(sha256(invitation.token())));
        assertFalse(audit.contains(user.password()));
        assertTrue(handler.lines().stream()
                .noneMatch(line -> line.contains(invitation.token()) || line.contains(user.password())));
    }

    @Test
    void aNewInvitationForAnAddressRevokesTheEarlierOne() {
        String email = newEmail();
        Invitation first = TestUsers.invite(email, "reader");
        Invitation second = TestUsers.invite(email.toUpperCase(Locale.ROOT), "editor");

        page(first.token()).then().statusCode(404);
        page(second.token()).then().statusCode(200);
    }

    @Test
    void anAddressThatHasAnAccountCannotBeInvitedWhateverItsCase() {
        TestUser user = TestUsers.create("reader");

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("email", user.email().toUpperCase(Locale.ROOT), "role", "editor"))
                .when().post("/api/v1/admin/invitations")
                .then().statusCode(409);
    }

    @Test
    void anInvitationCannotCreateAnAdministrator() {
        for (String role : List.of("admin", "INSTANCE_ADMIN")) {
            ApiKeys.asAdmin()
                    .contentType("application/json")
                    .body(Map.of("email", newEmail(), "role", role))
                    .when().post("/api/v1/admin/invitations")
                    .then().statusCode(400);
        }
    }

    @Test
    void theAcceptancePageKeepsThePasswordPolicyAndTheUserNames() {
        String token = TestUsers.invite(newEmail(), "reader").token();

        TestUsers.chooseAccount(token, newName(), "too-short")
                .response().then().statusCode(422).body(containsString("at least 20"));
        TestUsers.chooseAccount(token, SecurityTestResource.ADMIN_USERNAME.toUpperCase(Locale.ROOT),
                "a-long-test-only-passphrase-taken")
                .response().then().statusCode(422).body(containsString("not available"));
        TestUsers.chooseAccount(token, SecurityTestResource.ADMIN_USERNAME, "too-short")
                .response().then().statusCode(422)
                .body(containsString("at least 20"))
                .body(not(containsString("not available")));
        TestUsers.chooseAccount(token, "a b", "a-long-test-only-passphrase-name")
                .response().then().statusCode(422);
        page(token).then().statusCode(200);
    }

    @Test
    void ofTwoAcceptancesAtOnceOnlyOneCreatesAnAccount() {
        String token = TestUsers.invite(newEmail(), "reader").token();
        Pending first = prepare(token);
        Pending second = prepare(token);

        CompletableFuture<Integer> one = CompletableFuture.supplyAsync(() -> confirm(token, first));
        CompletableFuture<Integer> other = CompletableFuture.supplyAsync(() -> confirm(token, second));

        assertEquals(List.of(200, 404), List.of(one.join(), other.join()).stream().sorted().toList());
    }

    @Test
    void disablingAUserRevokesThePendingInvitationsTheyCreated() throws SQLException {
        TestUser user = TestUsers.create("reader");
        Invitation invitation = TestUsers.invite(newEmail(), "reader");
        execute("update user_invitation set created_by = '" + user.id() + "' where id = '" + invitation.id() + "'");
        page(invitation.token()).then().statusCode(200);

        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user.id() + "/disable").then().statusCode(200);

        page(invitation.token()).then().statusCode(404);
    }

    @Test
    void anInvitedUserCannotListOrRevokeInvitations() {
        Invitation other = TestUsers.invite(newEmail(), "reader");
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();

        withBearer(bearer).when().get("/api/v1/admin/invitations").then().statusCode(403);
        withBearer(bearer).when().delete("/api/v1/admin/invitations/" + other.id()).then().statusCode(403);
        page(other.token()).then().statusCode(200);
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", config("quarkus.datasource.username"));
        credentials.setProperty("password", config("quarkus.datasource.password"));
        return new Driver().connect(config("quarkus.datasource.jdbc.url"), credentials);
    }

    private static String config(String key) {
        return ConfigProvider.getConfig().getValue(key, String.class);
    }

    private void execute(String sql) throws SQLException {
        try (Connection db = database(); PreparedStatement statement = db.prepareStatement(sql)) {
            statement.executeUpdate();
        }
    }

    private record Pending(String cookie, byte[] secret) {
    }

    private static Pending prepare(String token) {
        ExtractableResponse<Response> enrolment = TestUsers.chooseAccount(token, newName(),
                "a-long-test-only-passphrase-for-a-race");
        assertEquals(200, enrolment.statusCode());
        String secret = enrolment.asString().split("class=\"totp-secret\">")[1].split("<")[0];
        return new Pending(enrolment.cookie(TestUsers.PENDING_COOKIE),
                TotpCodec.decodeBase32(secret));
    }

    private static int confirm(String token, Pending pending) {
        return given().cookie(TestUsers.PENDING_COOKIE, pending.cookie())
                .formParam("token", token)
                .formParam("code", TotpCodec.generateCode(pending.secret(),
                        Instant.now()))
                .when().post("/ui/invitation/confirm")
                .statusCode();
    }

    private static Response page(String token) {
        return given().queryParam("token", token).when().get("/ui/invitation");
    }

    private static String newEmail() {
        return "invited-" + UUID.randomUUID() + "@example.org";
    }

    private static String newName() {
        return "invited-" + UUID.randomUUID().toString().substring(0, 18);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static final class CapturingHandler extends Handler {

        private final List<String> lines = new CopyOnWriteArrayList<>();

        @Override
        public void publish(LogRecord record) {
            lines.add(String.valueOf(record.getMessage()) + String.valueOf(Arrays.toString(
                    record.getParameters())) + String.valueOf(record.getThrown()));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        List<String> lines() {
            return lines;
        }
    }
}
