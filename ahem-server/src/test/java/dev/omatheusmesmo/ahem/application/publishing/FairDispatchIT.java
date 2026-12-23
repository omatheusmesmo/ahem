package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(PublicationEngineIT.LoopbackProfile.class)
class FairDispatchIT {

    private static final int BACKLOG = 200;

    DevServicesContext devServices;

    @Test
    void theScheduledDispatcherPublishesForASecondUserWhileTheFirstHasHundredsQueued() throws Exception {
        UUID busy = UUID.randomUUID();
        UUID quiet = UUID.randomUUID();
        UUID busyAccount = UUID.randomUUID();
        UUID quietAccount = UUID.randomUUID();
        Instant due = Instant.now().minusSeconds(60);

        try (Connection db = database()) {
            insertUser(db, busy);
            insertUser(db, quiet);
            insertAccount(db, busy, busyAccount);
            insertAccount(db, quiet, quietAccount);
            db.setAutoCommit(false);
            for (int i = 0; i < BACKLOG; i++) {
                insertPublication(db, busy, busyAccount, UUID.randomUUID(), due);
            }
            UUID waiting = UUID.randomUUID();
            insertPublication(db, quiet, quietAccount, waiting, due.plusSeconds(1));
            db.commit();
            db.setAutoCommit(true);

            try {
                Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
                String status = null;
                while (Instant.now().isBefore(deadline) && !"PUBLISHED".equals(status)) {
                    Thread.sleep(200);
                    status = query(db, "select status from publication where id = ?", waiting);
                }
                assertEquals("PUBLISHED", status, "The second user is still waiting");
                String stillQueued = query(db,
                        "select count(*) from publication where account_id = ? and status = 'APPROVED'", busyAccount);
                assertTrue(Integer.parseInt(stillQueued) > BACKLOG / 2, "left in the backlog: " + stillQueued);
            } finally {
                delete(db, "delete from publication where account_id = ?", busyAccount);
                delete(db, "delete from publication where account_id = ?", quietAccount);
                delete(db, "delete from social_account where id = ?", busyAccount);
                delete(db, "delete from social_account where id = ?", quietAccount);
                delete(db, "delete from app_user where id = ?", busy);
                delete(db, "delete from app_user where id = ?", quiet);
            }
        }
    }

    private static void insertUser(Connection db, UUID id) throws SQLException {
        try (PreparedStatement insert = db.prepareStatement("""
                insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts,
                    created_at, updated_at, instance_role, role_ceiling, status)
                values (?, ?, '!', false, 1, 0, now(), now(), 'USER', 'APPROVER', 'ACTIVE')
                """)) {
            insert.setObject(1, id);
            insert.setString(2, "fair-" + id);
            insert.executeUpdate();
        }
    }

    private static void insertAccount(Connection db, UUID owner, UUID id) throws SQLException {
        try (PreparedStatement insert = db.prepareStatement("""
                insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at,
                    updated_at)
                values (?, ?, 'X', ?, ?, 'ACTIVE', now(), now())
                """)) {
            insert.setObject(1, owner);
            insert.setObject(2, id);
            insert.setString(3, "ext-" + id);
            insert.setString(4, "@fair-" + id);
            insert.executeUpdate();
        }
    }

    private static void insertPublication(Connection db, UUID owner, UUID account, UUID id, Instant scheduledAt)
            throws SQLException {
        try (PreparedStatement insert = db.prepareStatement("""
                insert into publication (owner_user_id, id, account_id, network, format, status, scheduled_at,
                    approved_at, ai_generated, version, created_at, updated_at)
                values (?, ?, ?, 'X', 'X_THREAD', 'APPROVED', ?, ?, false, 0, ?, ?)
                """)) {
            insert.setObject(1, owner);
            insert.setObject(2, id);
            insert.setObject(3, account);
            for (int column = 4; column <= 7; column++) {
                insert.setTimestamp(column, Timestamp.from(scheduledAt));
            }
            insert.executeUpdate();
        }
        try (PreparedStatement item = db.prepareStatement("""
                insert into publication_item (id, publication_id, position, title, text)
                values (?, ?, 0, 'Fair', 'Made up text')
                """)) {
            item.setObject(1, UUID.randomUUID());
            item.setObject(2, id);
            item.executeUpdate();
        }
    }

    private static String query(Connection db, String sql, UUID id) throws SQLException {
        try (PreparedStatement select = db.prepareStatement(sql)) {
            select.setObject(1, id);
            try (ResultSet rows = select.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private static void delete(Connection db, String sql, UUID id) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            statement.setObject(1, id);
            statement.executeUpdate();
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
