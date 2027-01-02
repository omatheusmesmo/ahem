package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PublishingRulesResourceTest {

    private static final String YOUTUBE_SHORT = "networks.find { it.network == 'YOUTUBE' }"
            + ".formats.find { it.format == 'YOUTUBE_SHORT' }";

    private static final String LINKEDIN_POST = "networks.find { it.network == 'LINKEDIN' }"
            + ".formats.find { it.format == 'LINKEDIN_POST' }";

    @Test
    void aReaderSeesTheDefaultCalendarPolicyAndLimits() {
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/rules")
                .then()
                .statusCode(200)
                .contentType("application/json")
                .body("calendar.minLeadTime", equalTo("PT5M"))
                .body("calendar.maxPublicationsPerNetworkPerDay", equalTo(1))
                .body("calendar.defaultSlots.find { it.network == 'LINKEDIN' }.localTime", equalTo("09:00"))
                .body("calendar.defaultSlots.find { it.network == 'X' }.localTime", equalTo("10:00"))
                .body("calendar.rules.find { it.rule == 'FORMAT_MIX' }.severity", equalTo("WARNING"))
                .body("networks.network", contains("X", "LINKEDIN", "INSTAGRAM", "YOUTUBE"))
                .body("networks.find { it.network == 'LINKEDIN' }.dailyPublishingCapPerAccount", equalTo(5))
                .body("networks.find { it.network == 'X' }.formats[0].text.maxCharacters", equalTo(280))
                .body("networks.find { it.network == 'X' }.formats[0].media.maxAttachmentsPerItem", equalTo(20))
                .body("networks.find { it.network == 'X' }.formats[0].media.maxAttachments", nullValue())
                .body(LINKEDIN_POST + ".singleItem", equalTo(true))
                .body(LINKEDIN_POST + ".text.maxCharacters", equalTo(3000))
                .body(LINKEDIN_POST + ".text.maxAltTextCharacters", equalTo(1000))
                .body(LINKEDIN_POST + ".media.maxAttachments", equalTo(20))
                .body(LINKEDIN_POST + ".media.maxSizeBytes", equalTo(5_000_000))
                .body(LINKEDIN_POST + ".media.maxImagePixels", equalTo(36_152_319))
                .body(LINKEDIN_POST + ".media.contentTypes", contains("image/jpeg", "image/png"))
                .body(YOUTUBE_SHORT + ".text.maxTitleCharacters", equalTo(100))
                .body(YOUTUBE_SHORT + ".text.forbiddenCharacters", equalTo("<>"))
                .body(YOUTUBE_SHORT + ".media.maxDurationMs", equalTo(180000))
                .body(YOUTUBE_SHORT + ".media.contentTypes", hasItem("video/mp4"));
    }

    @Test
    void anonymousCallersAreRefused() {
        given()
                .when().get("/api/v1/rules")
                .then()
                .statusCode(401);
    }
}
