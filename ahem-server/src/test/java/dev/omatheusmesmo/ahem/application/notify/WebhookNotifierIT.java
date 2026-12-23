package dev.omatheusmesmo.ahem.application.notify;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@QuarkusTestResource(WebhookTestResource.class)
@TestProfile(WebhookNotifierIT.WebhookProfile.class)
class WebhookNotifierIT {

    @InjectWebhookServer
    WireMockServer webhookServer;

    DevServicesContext devServices;

    @Test
    void packagedServerSendsSignedWebhookAfterLoopbackPublish() throws Exception {
        webhookServer.resetAll();
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));

        UUID accountId = UUID.randomUUID();
        UUID pubId = UUID.randomUUID();
        Instant now = Instant.now().minusSeconds(5);

        try (Connection db = database()) {
            insertApprovedPublication(db, accountId, pubId, now);
        }

        try {
            Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
            List<LoggedRequest> matching = List.of();
            while (Instant.now().isBefore(deadline)) {
                matching = webhookServer.findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))).stream()
                        .filter(req -> req.getBodyAsString().contains(pubId.toString()))
                        .toList();
                if (!matching.isEmpty()) {
                    break;
                }
                Thread.sleep(200);
            }
            assertEquals(1, matching.size(), "Expected signed webhook for publication " + pubId);
            LoggedRequest delivered = matching.getFirst();
            String body = delivered.getBodyAsString();
            assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                    delivered.getHeader("X-Ahem-Signature-256"));
            assertTrue(body.contains("\"status\":\"PUBLISHED\""));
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
            }
        }
    }

    private void insertApprovedPublication(Connection db, UUID accountId, UUID pubId, Instant now) throws Exception {
        try (PreparedStatement insertAccount = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'Webhook IT', 'ACTIVE', ?, ?)
                        """)) {
            insertAccount.setObject(1, accountId);
            insertAccount.setString(2, "ext-" + accountId);
            insertAccount.setString(3, "@hookit-" + accountId);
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
                values (?, ?, 0, 'Webhook IT', 'Hello webhook')
                """)) {
            insertItem.setObject(1, UUID.randomUUID());
            insertItem.setObject(2, pubId);
            insertItem.executeUpdate();
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    public static final class WebhookProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.scheduler.enabled", "true",
                    "ahem.scheduler.loopback-publisher-enabled", "true",
                    "ahem.scheduler.poll-interval", "1s");
        }
    }
}
