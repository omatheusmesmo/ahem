package dev.omatheusmesmo.ahem.application.publishing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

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

import dev.omatheusmesmo.ahem.application.notify.WebhookNotifier;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.Versions;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@QuarkusTestResource(WebhookTestResource.class)
@TestProfile(PublishingGracePeriodIT.LongGracePeriodProfile.class)
class PublishingGracePeriodIT {

    private static final String TEXT = "grace-period-post-body";

    DevServicesContext devServices;

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Test
    void packagedServerHoldsPublishNowAlertsAndLetsItBeCancelled() throws Exception {
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));
        UUID account = insertAccount();
        String id = ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("accountId", account.toString(), "format", "X_THREAD",
                        "items", List.of(Map.of("position", 0, "text", TEXT, "media", List.of()))))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id");

        ApiKeys.asAdmin().when().post(Versions.publishNowPath(id)).then().statusCode(200);

        LoggedRequest alert = awaitAlert(id);
        String body = alert.getBodyAsString();
        assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                alert.getHeader("X-Ahem-Signature-256"));
        assertFalse(body.contains(TEXT), "The alert carries the post text");

        Thread.sleep(Duration.ofSeconds(4));
        ApiKeys.asAdmin().when().get("/api/v1/publications/" + id)
                .then().statusCode(200).body("status", equalTo("APPROVED"));
        ApiKeys.asAdmin().when().post("/api/v1/publications/" + id + "/cancel")
                .then().statusCode(200).body("status", equalTo("CANCELLED"));
    }

    private LoggedRequest awaitAlert(String publicationId) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            List<LoggedRequest> found = webhookServer
                    .findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))).stream()
                    .filter(request -> isPublishNowAlert(request, publicationId))
                    .toList();
            if (!found.isEmpty()) {
                return found.getFirst();
            }
            Thread.sleep(100);
        }
        return fail("No publish now alert arrived");
    }

    private static boolean isPublishNowAlert(LoggedRequest request, String publicationId) {
        if (!"security.alert".equals(request.getHeader("X-Ahem-Event"))) {
            return false;
        }
        JqValue json = JqValues.parse(request.getBodyAsString());
        return "PUBLICATION_PUBLISH_NOW".equals(json.getField("alert").asText())
                && publicationId.equals(json.getField("publicationId").asText());
    }

    private UUID insertAccount() throws Exception {
        UUID accountId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        try (Connection db = database();
                PreparedStatement insert = db.prepareStatement("""
                        insert into social_account
                            (id, network, external_id, handle, display_name, status, created_at, updated_at, owner_user_id)
                        values (?, 'X', ?, ?, 'Grace X', 'ACTIVE', ?, ?,
                            (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1))
                        """)) {
            insert.setObject(1, accountId);
            insert.setString(2, "ext-" + accountId);
            insert.setString(3, "@grace-" + accountId);
            insert.setTimestamp(4, now);
            insert.setTimestamp(5, now);
            insert.executeUpdate();
        }
        return accountId;
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }

    public static final class LongGracePeriodProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.scheduler.enabled", "true",
                    "ahem.scheduler.loopback-publisher-enabled", "true",
                    "ahem.scheduler.poll-interval", "1s",
                    "ahem.publishing.grace-period", "PT1H");
        }
    }
}
