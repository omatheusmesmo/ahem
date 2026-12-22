package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ConfiguredPublishingRulesProfile.class)
class ConfiguredPublishingRulesTest {

    @Test
    void theRulesFollowTheServerConfiguration() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/rules")
                .then()
                .statusCode(200)
                .body("calendar.minLeadTime", equalTo("PT42M"))
                .body("calendar.defaultSlots.find { it.network == 'X' }.localTime", equalTo("07:45"))
                .body("calendar.rules.find { it.rule == 'FORMAT_MIX' }.severity", equalTo("OFF"))
                .body("networks.find { it.network == 'X' }.dailyPublishingCapPerAccount", equalTo(7));
    }
}
