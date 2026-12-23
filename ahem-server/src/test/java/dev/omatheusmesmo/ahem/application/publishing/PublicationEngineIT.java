package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.JsonLog;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;

@QuarkusIntegrationTest
@TestProfile(PublicationEngineIT.LoopbackProfile.class)
class PublicationEngineIT {

    private static final JsonLog LOG = new JsonLog("publications");

    DevServicesContext devServices;

    @Test
    void scheduledLoopbackPublicationCompletesEndToEndInPackagedApplication() throws Exception {
        UUID accountId = UUID.randomUUID();
        UUID pubId = UUID.randomUUID();
        Instant now = Instant.now().minusSeconds(5);

        try (Connection db = database()) {
            try (PreparedStatement insertAccount = db.prepareStatement(
                    """
                            insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'Loopback X', 'ACTIVE', ?, ?)
                            """)) {
                insertAccount.setObject(1, accountId);
                insertAccount.setString(2, "ext-" + accountId);
                insertAccount.setString(3, "@loopback-" + accountId);
                insertAccount.setTimestamp(4, Timestamp.from(now));
                insertAccount.setTimestamp(5, Timestamp.from(now));
                insertAccount.executeUpdate();
            }

            try (PreparedStatement insertPub = db.prepareStatement(
                    """
                            insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at,
                                approved_at, ai_generated, version, created_at, updated_at)
                            values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, null, ?, 'X', 'X_THREAD', 'APPROVED', ?, ?, false, 0, ?, ?)
                            """)) {
                insertPub.setObject(1, pubId);
                insertPub.setObject(2, accountId);
                insertPub.setTimestamp(3, Timestamp.from(now));
                insertPub.setTimestamp(4, Timestamp.from(now));
                insertPub.setTimestamp(5, Timestamp.from(now));
                insertPub.setTimestamp(6, Timestamp.from(now));
                insertPub.executeUpdate();
            }

            try (PreparedStatement insertItem = db.prepareStatement("""
                    insert into publication_item (id, publication_id, position, title, text)
                    values (?, ?, 0, 'Loopback', 'Hello from IT')
                    """)) {
                insertItem.setObject(1, UUID.randomUUID());
                insertItem.setObject(2, pubId);
                insertItem.executeUpdate();
            }
        }

        try {
            Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
            String finalStatus = null;
            String externalId = null;
            String permalink = null;
            Timestamp publishedAt = null;
            Timestamp lockedUntil = null;

            while (Instant.now().isBefore(deadline)) {
                try (Connection db = database();
                        PreparedStatement query = db.prepareStatement("""
                                select status, external_id, permalink, published_at, locked_until
                                from publication where id = ?
                                """)) {
                    query.setObject(1, pubId);
                    try (ResultSet rs = query.executeQuery()) {
                        if (rs.next()) {
                            finalStatus = rs.getString("status");
                            externalId = rs.getString("external_id");
                            permalink = rs.getString("permalink");
                            publishedAt = rs.getTimestamp("published_at");
                            lockedUntil = rs.getTimestamp("locked_until");
                            if ("PUBLISHED".equals(finalStatus)) {
                                break;
                            }
                        }
                    }
                }
                Thread.sleep(200);
            }

            assertEquals("PUBLISHED", finalStatus, "Timed out waiting for packaged scheduler to publish");
            assertEquals("loopback-" + pubId, externalId);
            assertEquals("https://x.com/loopback/status/loopback-" + pubId, permalink);
            assertNotNull(publishedAt);
            assertNull(lockedUntil);

            JsonPath published = LOG.await("the publication as published",
                    line -> pubId.toString().equals(line.getString("mdc.publicationId"))
                            && "PUBLISHED".equals(line.getString("mdc.toStatus")));
            assertEquals("publication.status", published.getString("mdc.event"));
            JsonPath step = LOG.await("publication.step", "publicationId", pubId.toString());
            assertEquals("DONE", step.getString("mdc.outcome"));
            assertEquals(accountId.toString(), step.getString("mdc.accountId"));
            assertNotNull(step.getString("mdc.runId"));
            assertEquals(step.getString("mdc.runId"), published.getString("mdc.runId"));

            try (Connection db = database();
                    PreparedStatement countDone = db.prepareStatement("""
                            select count(*) from publication_step
                            where publication_id = ? and status = 'DONE'
                            """)) {
                countDone.setObject(1, pubId);
                try (ResultSet rs = countDone.executeQuery()) {
                    rs.next();
                    assertEquals(3, rs.getInt(1));
                }
            }
        } finally {
            try (Connection db = database()) {
                try (PreparedStatement deletePub = db.prepareStatement("delete from publication where account_id = ?")) {
                    deletePub.setObject(1, accountId);
                    deletePub.executeUpdate();
                }
                try (PreparedStatement deleteAcct = db.prepareStatement("delete from social_account where id = ?")) {
                    deleteAcct.setObject(1, accountId);
                    deleteAcct.executeUpdate();
                }
            } catch (Exception ignored) {
                fail("Cleanup failed");
            }
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    public static final class LoopbackProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>(LOG.configuration());
            overrides.put("quarkus.scheduler.enabled", "true");
            overrides.put("ahem.scheduler.loopback-publisher-enabled", "true");
            overrides.put("ahem.scheduler.poll-interval", "1s");
            return overrides;
        }
    }
}
