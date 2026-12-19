package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class InstagramImageTranscodingTest {

    private static final String INVALID_RATIO = "Instagram feed image aspect ratio must be between 4:5 and 1.91:1";

    @Test
    void convertsTransparentPngWithExpectedDimensions() throws Exception {
        byte[] png = MediaFixtures.transparentPng(1080, 1350);
        String id = upload(png);
        try {
            byte[] jpeg = prepareJpeg(id);
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(jpeg));
            assertNotNull(decoded);
            assertEquals(1080, decoded.getWidth());
            assertEquals(1350, decoded.getHeight());
            assertNear(Color.WHITE, new Color(decoded.getRGB(0, 0)));
            assertNear(Color.RED, new Color(decoded.getRGB(540, 675)));
            decoded.flush();
        } finally {
            delete(id);
        }
    }

    @Test
    void registersAnExistingJpegWithoutChangingItsBytes() {
        byte[] jpeg = MediaFixtures.jpeg(1080, 1350);
        String id = upload("slide.jpg", jpeg, "image/jpeg");
        try {
            assertArrayEquals(jpeg, prepareJpeg(id));
        } finally {
            delete(id);
        }
    }

    @Test
    void rejectsInstagramImageWithInvalidAspectRatio() {
        String id = upload(MediaFixtures.transparentPng(1080, 2000));
        try {
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().post("/api/v1/media/" + id + "/variants/jpeg")
                    .then()
                    .statusCode(422)
                    .contentType("application/problem+json")
                    .body("detail", equalTo(INVALID_RATIO));
        } finally {
            delete(id);
        }
    }

    private String upload(byte[] png) {
        return upload("slide.png", png, "image/png");
    }

    private String upload(String filename, byte[] content, String contentType) {
        return ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, content, contentType)
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id");
    }

    private byte[] prepareJpeg(String id) {
        return ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/media/" + id + "/variants/jpeg")
                .then()
                .statusCode(200)
                .contentType("image/jpeg")
                .header("Cache-Control", equalTo("no-store"))
                .extract().asByteArray();
    }

    private void delete(String id) {
        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().delete("/api/v1/media/" + id)
                .then()
                .statusCode(204);
    }

    private static void assertNear(Color expected, Color actual) {
        assertTrue(Math.abs(expected.getRed() - actual.getRed()) < 20);
        assertTrue(Math.abs(expected.getGreen() - actual.getGreen()) < 20);
        assertTrue(Math.abs(expected.getBlue() - actual.getBlue()) < 20);
    }
}
