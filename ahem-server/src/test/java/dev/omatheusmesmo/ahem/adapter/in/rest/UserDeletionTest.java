package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Deleting user B leaves nothing of B and everything of user A, including the file and the network account they
 * both have.
 */
@QuarkusTest
class UserDeletionTest {

    private static final String AUDITED = "select count(*) from audit_event where actor_user_id = ?";

    @Test
    void deletingAUserRemovesWhatTheyOwnAndNothingOfAnotherUser() throws SQLException {
        TestUser a = TestUsers.create("approver");
        TestUser b = TestUsers.create("approver");
        String aToken = a.authorize("approver").accessToken();
        String bToken = b.authorize("approver").accessToken();
        byte[] shared = MediaFixtures.png(16, 16, UUID.randomUUID().toString().getBytes());
        String aMedia = upload(aToken, shared);
        upload(bToken, shared);
        String channel = "ext-" + UUID.randomUUID();
        UUID aAccount = insertAccount(a.id(), channel);
        UUID bAccount = insertAccount(b.id(), channel);
        String slug = "gone-" + UUID.randomUUID().toString().substring(0, 8);
        withBearer(bToken).contentType("application/json").body(Map.of("slug", slug, "title", "Series of B"))
                .when().post("/api/v1/series").then().statusCode(201);
        String publication = withBearer(bToken).contentType("application/json")
                .body(Map.of("accountId", bAccount.toString(), "format", "X_THREAD",
                        "items", List.of(Map.of("position", 0, "text", "Made up text"))))
                .when().post("/api/v1/publications").then().statusCode(201).extract().path("id");
        withBearer(bToken).contentType("application/json").body(Map.of("scheduledAt", "2031-05-05T10:00:00Z"))
                .when().post("/api/v1/publications/" + publication + "/schedule").then().statusCode(200);

        int audited = count(AUDITED, b.id());
        assertTrue(audited > 0);

        Path media = SecurityTestResource.mediaRoot();
        assertTrue(Files.isDirectory(media.resolve(b.id().toString())));

        delete(b.id(), 204);

        assertFalse(Files.exists(media.resolve(b.id().toString())));
        assertTrue(Files.isDirectory(media.resolve(a.id().toString())));
        withBearer(bToken).when().get("/api/v1/me").then().statusCode(401);
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + b.id()).then().statusCode(404);
        delete(b.id(), 404);
        assertEquals(0, count("select count(*) from series where owner_user_id = ?", b.id()));
        assertEquals(0, count("select count(*) from publication where owner_user_id = ?", b.id()));
        assertEquals(0, count("select count(*) from media_asset where owner_user_id = ?", b.id()));
        assertEquals(0, count("select count(*) from social_account where owner_user_id = ?", b.id()));
        assertEquals(1, count("select count(*) from social_account where id = ?", aAccount));
        assertEquals(audited, count(AUDITED, b.id()));
        withBearer(aToken).when().get("/api/v1/media/" + aMedia + "/content").then().statusCode(200);
    }

    @Test
    void aDeletionThatCannotFinishStaysPendingAndIsFinishedLater() throws SQLException {
        TestUser user = TestUsers.create("approver");
        UUID account = insertAccount(user.id(), "ext-" + UUID.randomUUID());
        insertUnreadableCredential(account, user.id());

        delete(user.id(), 202);

        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id()).then().statusCode(200)
                .body("status", equalTo("DELETING"));
        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user.id() + "/enable").then().statusCode(409);

        execute("delete from credential where account_id = ?", account);
        delete(user.id(), 204);
    }

    @Test
    void aFileAnotherUserAlsoPointsAtSurvivesAndAnUnsharedOneGoes() throws Exception {
        TestUser a = TestUsers.create("approver");
        TestUser b = TestUsers.create("approver");
        Path media = SecurityTestResource.mediaRoot();
        String shared = "aa/bb/" + UUID.randomUUID();
        String own = "aa/bb/" + UUID.randomUUID();
        Files.createDirectories(media.resolve("aa/bb"));
        Files.writeString(media.resolve(shared), "made up");
        Files.writeString(media.resolve(own), "made up");
        insertMedia(a.id(), shared);
        insertMedia(b.id(), shared);
        insertMedia(b.id(), own);

        delete(b.id(), 204);

        assertTrue(Files.exists(media.resolve(shared)));
        assertFalse(Files.exists(media.resolve(own)));
        execute("delete from media_asset where storage_path = ?", shared);
        Files.delete(media.resolve(shared));
    }

    @Test
    void theQuotaOfASharedChannelAndTheRecordedSpendAreKept() throws SQLException {
        TestUser a = TestUsers.create("approver");
        TestUser b = TestUsers.create("approver");
        String channel = "ext-" + UUID.randomUUID();
        UUID aAccount = insertAccount(a.id(), "YOUTUBE", channel);
        UUID bAccount = insertAccount(b.id(), "YOUTUBE", channel);
        insertQuota(aAccount, 100);
        insertQuota(bAccount, 40);
        UUID cost = UUID.randomUUID();
        execute("insert into x_read_cost (id, account_id, tweet_count, cost_usd, recorded_at)"
                + " values (?, ?, 1, 0.005, now())", cost, bAccount);

        delete(b.id(), 204);

        assertEquals(140, count("select units_used from youtube_quota_usage where account_id = ?", aAccount));
        assertEquals(1, count("select count(*) from x_read_cost where id = ? and account_id is null"
                + " and cost_usd = 0.005", cost));
    }

    @Test
    void aPublicationBeingSentKeepsTheDeletionWaiting() throws SQLException {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        UUID account = insertAccount(user.id(), "ext-" + UUID.randomUUID());
        String publication = withBearer(token).contentType("application/json")
                .body(Map.of("accountId", account.toString(), "format", "X_THREAD",
                        "items", List.of(Map.of("position", 0, "text", "Made up text"))))
                .when().post("/api/v1/publications").then().statusCode(201).extract().path("id");
        execute("update publication set locked_until = now() + interval '1 hour', locked_by = 'made-up'"
                + " where id = ?", UUID.fromString(publication));

        delete(user.id(), 202);

        assertEquals(1, count("select count(*) from publication where owner_user_id = ?", user.id()));
        assertEquals(1, count("select count(*) from social_account where id = ?", account));
        execute("update publication set locked_until = null, locked_by = null where id = ?",
                UUID.fromString(publication));
        delete(user.id(), 204);
    }

    @Test
    void youCannotDeleteYourselfEvenWithAnotherAdministrator() throws SQLException {
        TestUser other = TestUsers.create("approver");
        execute("update app_user set instance_role = 'INSTANCE_ADMIN' where id = ?", other.id());
        try {
            ApiKeys.asAdmin().when().delete("/api/v1/admin/users/" + Owners.freshAdmin()).then().statusCode(409)
                    .body("detail", containsString("your own"));
        } finally {
            execute("update app_user set instance_role = 'USER' where id = ?", other.id());
        }
    }

    @Test
    void aDeletionPastTheDeadlineRemovesTokensItCannotRead() throws SQLException {
        TestUser user = TestUsers.create("approver");
        UUID account = insertAccount(user.id(), "ext-" + UUID.randomUUID());
        insertUnreadableCredential(account, user.id());
        delete(user.id(), 202);
        execute("update app_user set disabled_at = now() - interval '2 days' where id = ? and status = 'DELETING'",
                user.id());

        delete(user.id(), 204);

        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id()).then().statusCode(404);
        assertEquals(1, count("select count(*) from audit_event where action = 'USER_DELETION_REVOCATION_SKIPPED'"
                + " and target like ?", user.id() + "%"));
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private static void delete(UUID user, int status) {
        ApiKeys.asAdmin().when().delete("/api/v1/admin/users/" + user).then().statusCode(status);
    }

    private static String upload(String token, byte[] bytes) {
        return withBearer(token).multiPart("file", "a.png", bytes, "image/png")
                .when().post("/api/v1/media").then().statusCode(201).extract().path("id");
    }

    private void insertQuota(UUID account, int units) throws SQLException {
        execute("insert into youtube_quota_usage (id, account_id, quota_date, bucket, units_used, updated_at)"
                + " values (?, ?, current_date, 'DEFAULT', ?, now())", UUID.randomUUID(), account, units);
    }

    private UUID insertAccount(UUID owner, String externalId) throws SQLException {
        return insertAccount(owner, "X", externalId);
    }

    private UUID insertAccount(UUID owner, String network, String externalId) throws SQLException {
        UUID id = UUID.randomUUID();
        Object now = OffsetDateTime.ofInstant(Instant.now(), ZoneOffset.UTC);
        execute("insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                + " owner_user_id) values (?, ?, ?, ?, 'ACTIVE', ?, ?, ?)",
                id, network, externalId, "@" + id, now, now, owner);
        return id;
    }

    private void insertMedia(UUID owner, String storagePath) throws SQLException {
        String hash = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
        execute("insert into media_asset (id, sha256, original_filename, content_type, size_bytes, storage_path,"
                + " created_at, last_uploaded_at, owner_user_id) values (?, ?, 'a.png', 'image/png', 7, ?, now(), now(), ?)",
                UUID.randomUUID(), hash, storagePath, owner);
    }

    private void insertUnreadableCredential(UUID account, UUID owner) throws SQLException {
        execute("insert into credential (id, account_id, owner_user_id, aad_version, kind, provider, ciphertext,"
                + " nonce, key_version, created_at, updated_at) values (?, ?, ?, 2, 'ACCESS_TOKEN', 'config',"
                + " decode('00', 'hex'), decode('00', 'hex'), 999, now(), now())",
                UUID.randomUUID(), account, owner);
    }

    private void execute(String sql, Object... parameters) throws SQLException {
        try (Connection db = database(); PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            statement.executeUpdate();
        }
    }

    private int count(String sql, Object... parameters) throws SQLException {
        try (Connection db = database(); PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
