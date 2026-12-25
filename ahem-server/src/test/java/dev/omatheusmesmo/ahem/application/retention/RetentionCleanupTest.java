package dev.omatheusmesmo.ahem.application.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Rows are seeded on both sides of each default cutoff, measured from a pinned clock.
 */
@QuarkusTest
class RetentionCleanupTest {

    private static final Duration MARGIN = Duration.ofMinutes(1);
    private static final Duration AUDIT_RETENTION = Duration.ofDays(180);
    private static final Duration GRACE = Duration.ofDays(1);
    private static final Duration REVOKED_RETENTION = Duration.ofDays(30);
    private static final Duration CLIENT_AGE = Duration.ofHours(24);
    private static final Duration LONG_AGO = Duration.ofDays(365);
    private static final int BATCH_SIZE = 500;
    private static final Pattern REMOVED = Pattern.compile("removed=(\\d+)");
    private static final String BOOTSTRAP_ADMIN_ID = "(select id from app_user where instance_role = 'INSTANCE_ADMIN'"
            + " order by created_at, id limit 1)";

    @Inject
    RetentionService retention;

    @Inject
    MutableClock clock;

    private Instant now;

    @BeforeEach
    void pinTheClock() {
        now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fix(now);
    }

    @AfterEach
    void releaseTheClock() {
        clock.reset();
    }

    @Test
    void removesAuditEventsOlderThanTheRetentionAndKeepsTheRest() throws SQLException {
        UUID old = insertAuditEvent(now.minus(AUDIT_RETENTION).minus(MARGIN));
        UUID recent = insertAuditEvent(now.minus(AUDIT_RETENTION).plus(MARGIN));

        retention.purge();

        assertEquals(0, count("audit_event", "id", old));
        assertEquals(1, count("audit_event", "id", recent));
    }

    @Test
    void deletesInBoundedBatchesAndRecordsEachOneWithItsCutoff() throws SQLException {
        now = now.plusSeconds(7);
        clock.fix(now);
        Instant cutoff = now.minus(AUDIT_RETENTION);
        String target = "batch-" + UUID.randomUUID();
        int seeded = BATCH_SIZE * 2 + 200;
        update("insert into audit_event (id, at, actor, actor_type, action, target, outcome)"
                + " select gen_random_uuid(), ?, 'test', 'test', 'TEST_SEED', ?, 'SUCCESS'"
                + " from generate_series(1, ?)", cutoff.minus(GRACE), target, seeded);

        retention.purge();

        assertEquals(0, count("audit_event", "target", target));
        List<Integer> batches = removedByBatch("audit\\_event removed=% before=" + cutoff);
        assertTrue(batches.size() >= 3, "expected at least three batches, got " + batches);
        assertTrue(batches.stream().allMatch(removed -> removed <= BATCH_SIZE), "unbounded batch in " + batches);
        assertTrue(batches.stream().mapToInt(Integer::intValue).sum() >= seeded);
    }

    @Test
    void removesExpiredCodesAndPendingStatesOnlyAfterTheGracePeriod() throws SQLException {
        String client = insertClient(now);
        UUID oldCode = insertCode(client, now.minus(GRACE).minus(MARGIN));
        UUID recentCode = insertCode(client, now.minus(GRACE).plus(MARGIN));
        String oldState = insertPending(now.minus(GRACE).minus(MARGIN));
        String recentState = insertPending(now.minus(GRACE).plus(MARGIN));
        UUID oldDevice = insertDeviceAuthorization(client, now.minus(GRACE).minus(MARGIN));
        UUID recentDevice = insertDeviceAuthorization(client, now.minus(GRACE).plus(MARGIN));

        retention.purge();

        assertEquals(0, count("oauth_device_authorization", "id", oldDevice));
        assertEquals(1, count("oauth_device_authorization", "id", recentDevice));
        assertEquals(0, count("oauth_authorization_code", "id", oldCode));
        assertEquals(1, count("oauth_authorization_code", "id", recentCode));
        assertEquals(0, count("oauth_pending", "state", oldState));
        assertEquals(1, count("oauth_pending", "state", recentState));
    }

    @Test
    void keepsAnActiveGrantItsClientAndItsUnexpiredTokensHoweverOld() throws SQLException {
        String client = insertClient(now.minus(LONG_AGO));
        UUID grant = insertGrant(client, now.minus(LONG_AGO), now.minus(LONG_AGO), null);
        UUID expiredLongAgo = insertToken(grant, now.minus(GRACE).minus(MARGIN));
        UUID expiredRecently = insertToken(grant, now.minus(GRACE).plus(MARGIN));
        UUID live = insertToken(grant, now.plus(GRACE));

        retention.purge();

        assertEquals(1, count("oauth_client", "id", client));
        assertEquals(1, count("oauth_grant", "id", grant));
        assertEquals(1, count("oauth_token", "id", live));
        assertEquals(1, count("oauth_token", "id", expiredRecently));
        assertEquals(0, count("oauth_token", "id", expiredLongAgo));
    }

    @Test
    void removesRevokedGrantsAndTheirTokensAfterTheRetention() throws SQLException {
        String client = insertClient(now);
        Instant old = now.minus(REVOKED_RETENTION).minus(MARGIN);
        Instant recent = now.minus(REVOKED_RETENTION).plus(MARGIN);
        UUID oldGrant = insertGrant(client, old, old, old);
        UUID oldToken = insertToken(oldGrant, now.plus(GRACE));
        UUID recentGrant = insertGrant(client, old, old, recent);
        UUID recentToken = insertToken(recentGrant, now.plus(GRACE));

        retention.purge();

        assertEquals(0, count("oauth_grant", "id", oldGrant));
        assertEquals(0, count("oauth_token", "id", oldToken));
        assertEquals(1, count("oauth_grant", "id", recentGrant));
        assertEquals(1, count("oauth_token", "id", recentToken));
    }

    @Test
    void removesGrantsThatHaveNoTokensLeftAfterTheRetention() throws SQLException {
        String client = insertClient(now);
        Instant old = now.minus(REVOKED_RETENTION).minus(MARGIN);
        Instant recent = now.minus(REVOKED_RETENTION).plus(MARGIN);
        UUID lapsed = insertGrant(client, now.minus(LONG_AGO), old, null);
        UUID recentlyUsed = insertGrant(client, now.minus(LONG_AGO), recent, null);

        retention.purge();

        assertEquals(0, count("oauth_grant", "id", lapsed));
        assertEquals(1, count("oauth_grant", "id", recentlyUsed));
    }

    @Test
    void removesOldClientsWithoutAGrantUnlessACodeIsStillLive() throws SQLException {
        Instant old = now.minus(CLIENT_AGE).minus(MARGIN);
        String abandoned = insertClient(old);
        String fresh = insertClient(now.minus(CLIENT_AGE).plus(MARGIN));
        String consenting = insertClient(old);
        insertCode(consenting, now.plus(MARGIN));

        retention.purge();

        assertEquals(0, count("oauth_client", "id", abandoned));
        assertEquals(1, count("oauth_client", "id", fresh));
        assertEquals(1, count("oauth_client", "id", consenting));
    }

    private UUID insertAuditEvent(Instant at) throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into audit_event (id, at, actor, actor_type, action, outcome)"
                + " values (?, ?, 'test', 'test', 'TEST_SEED', 'SUCCESS')", id, at);
        return id;
    }

    private String insertClient(Instant createdAt) throws SQLException {
        String id = "retention-" + UUID.randomUUID();
        update("insert into oauth_client (id, client_name, redirect_uris, token_endpoint_auth_method, created_at)"
                + " values (?, 'retention', 'http://127.0.0.1/callback', 'none', ?)", id, createdAt);
        return id;
    }

    private UUID insertCode(String client, Instant expiresAt) throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into oauth_authorization_code (id, code_hash, client_id, redirect_uri, code_challenge,"
                + " code_challenge_method, role, created_at, expires_at, owner_user_id)"
                + " values (?, ?, ?, 'http://127.0.0.1/callback', 'challenge', 'S256', 'READER', ?, ?, "
                + BOOTSTRAP_ADMIN_ID + ")",
                id, id.toString(), client, expiresAt, expiresAt);
        return id;
    }

    private UUID insertDeviceAuthorization(String client, Instant expiresAt) throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into oauth_device_authorization (id, device_code_hash, user_code_hash, client_id, status,"
                + " created_at, expires_at, interval_seconds) values (?, ?, ?, ?, 'PENDING', ?, ?, 10)",
                id, id.toString(), id.toString(), client, expiresAt, expiresAt);
        return id;
    }

    private UUID insertGrant(String client, Instant createdAt, Instant lastUsedAt, Instant revokedAt)
            throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into oauth_grant (id, client_id, client_name, role, created_at, last_used_at, revoked_at,"
                + " owner_user_id) values (?, ?, 'retention', 'READER', ?, ?, ?, " + BOOTSTRAP_ADMIN_ID + ")",
                id, client, createdAt, lastUsedAt, revokedAt);
        return id;
    }

    private UUID insertToken(UUID grant, Instant expiresAt) throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into oauth_token (id, grant_id, token_hash, kind, generation, created_at, expires_at)"
                + " values (?, ?, ?, 'REFRESH', 1, ?, ?)", id, grant, id.toString(), expiresAt, expiresAt);
        return id;
    }

    private String insertPending(Instant expiresAt) throws SQLException {
        String state = "retention-" + UUID.randomUUID();
        update("insert into oauth_pending (owner_user_id, state, network, pkce_verifier, redirect_uri, created_at, expires_at)"
                + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', 'verifier', 'http://127.0.0.1/callback', ?, ?)",
                state, expiresAt, expiresAt);
        return state;
    }

    private static void update(String sql, Object... values) throws SQLException {
        try (Connection database = database(); PreparedStatement statement = database.prepareStatement(sql)) {
            bind(statement, values);
            statement.executeUpdate();
        }
    }

    private static int count(String table, String column, Object value) throws SQLException {
        try (Connection database = database();
                PreparedStatement statement = database.prepareStatement(
                        "select count(*) from " + table + " where " + column + " = ?")) {
            bind(statement, value);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private static List<Integer> removedByBatch(String pattern) throws SQLException {
        try (Connection database = database();
                PreparedStatement statement = database.prepareStatement(
                        "select target from audit_event where action = 'RETENTION_PURGE' and target like ?")) {
            statement.setString(1, pattern);
            try (ResultSet rows = statement.executeQuery()) {
                List<Integer> removed = new ArrayList<>();
                while (rows.next()) {
                    Matcher matcher = REMOVED.matcher(rows.getString(1));
                    assertTrue(matcher.find());
                    removed.add(Integer.valueOf(matcher.group(1)));
                }
                return removed;
            }
        }
    }

    private static void bind(PreparedStatement statement, Object... values) throws SQLException {
        for (int index = 0; index < values.length; index++) {
            Object value = values[index] instanceof Instant instant
                    ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC)
                    : values[index];
            statement.setObject(index + 1, value);
        }
    }

    private static Connection database() throws SQLException {
        Config config = ConfigProvider.getConfig();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return DriverManager.getConnection(config.getValue("quarkus.datasource.jdbc.url", String.class), credentials);
    }
}
