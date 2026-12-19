package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.port.ImageTranscoder;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class InstagramImageVariantPersistenceTest {

    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";

    @InjectSpy
    ImageTranscoder transcoder;

    @Test
    void convertingTheSameAssetTwicePersistsOneVariant() throws Exception {
        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "slide.png", MediaFixtures.transparentPng(1080, 1350), "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id");
        UUID assetId = UUID.fromString(id);
        try {
            Mockito.clearInvocations(transcoder);
            byte[] first = prepareJpeg(id);
            byte[] second = prepareJpeg(id);

            assertArrayEquals(first, second);
            assertEquals(1, countVariants(assetId));
            Mockito.verify(transcoder, Mockito.times(1))
                    .transcodePngToJpeg(Mockito.any(Path.class), Mockito.any(Path.class));
        } finally {
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + id)
                    .then()
                    .statusCode(204);
        }
    }

    @Test
    void registeringAnExistingJpegPersistsItsVariantReference() throws Exception {
        byte[] jpeg = MediaFixtures.jpeg(1080, 1350);
        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "slide.jpg", jpeg, "image/jpeg")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id");
        try {
            Mockito.clearInvocations(transcoder);
            assertArrayEquals(jpeg, prepareJpeg(id));
            assertEquals(1, countVariants(UUID.fromString(id)));
            Mockito.verifyNoInteractions(transcoder);
        } finally {
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + id)
                    .then()
                    .statusCode(204);
        }
    }

    private byte[] prepareJpeg(String id) {
        return ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/media/" + id + "/variants/jpeg")
                .then()
                .statusCode(200)
                .contentType("image/jpeg")
                .extract().asByteArray();
    }

    private long countVariants(UUID assetId) throws SQLException {
        Config config = ConfigProvider.getConfig();
        Properties credentials = new Properties();
        credentials.setProperty("user", config.getValue(USERNAME, String.class));
        credentials.setProperty("password", config.getValue(PASSWORD, String.class));
        try (Connection db = new Driver().connect(config.getValue(URL, String.class), credentials);
                PreparedStatement query = db.prepareStatement(
                        "select count(*) from media_variant where asset_id = ? and variant_name = 'jpeg'")) {
            query.setObject(1, assetId);
            try (ResultSet result = query.executeQuery()) {
                result.next();
                return result.getLong(1);
            }
        }
    }
}
