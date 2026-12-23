package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.oneOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * The job runs by itself in the packaged application, so this waits for it: the shortest interval is one minute.
 */
@QuarkusIntegrationTest
@TestProfile(MediaCleanupIT.EveryMinute.class)
class MediaCleanupIT {

    private static final Duration PATIENCE = Duration.ofMinutes(3);

    DevServicesContext devServices;

    @Test
    void removesAnUnusedUploadAndTakesItBack() throws SQLException, InterruptedException {
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        String id = upload(png);
        backdate(UUID.fromString(id));

        awaitPurge(id);

        ApiKeys.asAdmin().when().get("/api/v1/media/" + id + "/content")
                .then().statusCode(404).body("detail", containsString("Upload the same file again"));

        assertEquals(id, upload(png));
        ApiKeys.asAdmin().when().get("/api/v1/media/" + id).then().statusCode(200).body("purgedAt", nullValue());
        ApiKeys.asAdmin().when().get("/api/v1/media/" + id + "/content").then().statusCode(200);
    }

    private static String upload(byte[] png) {
        return ApiKeys.asAdmin()
                .multiPart("file", "cleanup.png", png, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(oneOf(200, 201))
                .body("id", notNullValue())
                .extract().path("id");
    }

    private static void awaitPurge(String id) throws InterruptedException {
        Instant giveUp = Instant.now().plus(PATIENCE);
        while (ApiKeys.asAdmin().when().get("/api/v1/media/" + id).then().extract().path("purgedAt") == null) {
            if (Instant.now().isAfter(giveUp)) {
                throw new AssertionError("The media was not removed within " + PATIENCE);
            }
            Thread.sleep(Duration.ofSeconds(2));
        }
    }

    private void backdate(UUID id) throws SQLException {
        Map<String, String> properties = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        try (Connection connection = new Driver()
                .connect(properties.get("quarkus.datasource.jdbc.url"), credentials);
                PreparedStatement statement = connection
                        .prepareStatement("update media_asset set last_uploaded_at = ? where id = ?")) {
            statement.setObject(1, Instant.now().minus(Duration.ofDays(31)).atOffset(ZoneOffset.UTC));
            statement.setObject(2, id);
            statement.executeUpdate();
        }
    }

    public static class EveryMinute implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.scheduler.enabled", "true", "ahem.retention.interval", "PT1M");
        }
    }
}
