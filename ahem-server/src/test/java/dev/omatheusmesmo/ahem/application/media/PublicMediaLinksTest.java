package dev.omatheusmesmo.ahem.application.media;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks.IssuedPublicLink;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.PublicationMediaSeeds;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PublicMediaLinksTest {

    @Inject
    OwnerScope ownerScope;

    @Inject
    PublicMediaLinks links;

    @Inject
    PublicMediaConfig config;

    @Inject
    MutableClock clock;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void defaultTtlIsFifteenMinutesAndTheAccessLogOmitsTheToken() throws Exception {
        assertEquals(Duration.ofMinutes(15), config.ttl());
        byte[] png = MediaFixtures.png(24, 24, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "slide.png", png, "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id");
        UUID assetId = UUID.fromString(id);
        UUID accountId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        List<String> lines = new ArrayList<>();
        Logger logger = Logger.getLogger(HmacPublicMediaLinks.class.getName());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record instanceof ExtLogRecord ext && ext.getFormattedMessage() != null) {
                    lines.add(ext.getFormattedMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.INFO);
        logger.addHandler(handler);
        try (Connection db = database()) {
            PublicationMediaSeeds.insert(db, accountId, publicationId, UUID.randomUUID(), assetId, "PUBLISHING");
            Instant before = clock.instant();
            IssuedPublicLink issued = ownerScope.actingAs(Owners.admin(),
                    () -> links.issue(Owners.admin(), assetId, publicationId, null));
            Instant after = clock.instant();
            assertFalse(issued.expiresAt().isBefore(before.plus(Duration.ofMinutes(15))));
            assertFalse(issued.expiresAt().isAfter(after.plus(Duration.ofMinutes(15))));
            assertTrue(issued.url().getPath().startsWith("/public/media/"));
            assertTrue(issued.url().getPath().endsWith("/slide.png"));

            IssuedPublicLink shorter = ownerScope.actingAs(Owners.admin(),
                    () -> links.issue(Owners.admin(), assetId, publicationId, Duration.ofMinutes(2)));
            assertFalse(shorter.expiresAt().isBefore(before.plus(Duration.ofMinutes(2))));
            assertFalse(shorter.expiresAt().isAfter(after.plus(Duration.ofMinutes(2)).plusSeconds(1)));

            byte[] body = given().when().get(issued.url().getRawPath()).then().statusCode(200).extract().asByteArray();
            assertArrayEquals(png, body);

            String token = issued.url().getRawPath().split("/")[3];
            assertTrue(lines.stream().anyMatch(line -> line.contains(assetId.toString()) && line.contains("client=")));
            assertTrue(lines.stream().noneMatch(line -> line.contains(token)));
        } finally {
            logger.removeHandler(handler);
            try (Connection db = database()) {
                PublicationMediaSeeds.delete(db, accountId, publicationId);
            } catch (SQLException ignored) {
            }
        }
    }

    private static Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }
}
