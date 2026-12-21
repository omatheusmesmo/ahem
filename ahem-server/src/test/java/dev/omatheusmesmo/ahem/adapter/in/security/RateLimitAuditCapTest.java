package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.loginAttempt;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.uniqueIpv4;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(RateLimitAuditCapTestProfile.class)
class RateLimitAuditCapTest {

    private static final int ADDRESSES = 6;
    private static final int CAP = 3;

    @Test
    void refusalRowsAreCappedForTheWholeInstanceAndOneSummaryRowIsWritten() {
        List<String> addresses = new ArrayList<>();
        for (int attempt = 1; attempt <= ADDRESSES; attempt++) {
            String address = uniqueIpv4();
            addresses.add(address);
            assertEquals(302, loginAttempt(address).statusCode());
            assertEquals(429, loginAttempt(address).statusCode());
        }
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        long refusalRows = events.stream()
                .filter(event -> "RATE_LIMITED".equals(event.get("action")))
                .filter(event -> "ui-login".equals(event.get("target")))
                .filter(event -> addresses.contains(event.get("clientAddress")))
                .count();
        long summaryRows = events.stream()
                .filter(event -> "RATE_LIMITED".equals(event.get("action")))
                .filter(event -> "rate-limit-audit-cap".equals(event.get("target")))
                .filter(event -> addresses.contains(event.get("clientAddress")))
                .count();
        assertEquals(CAP, refusalRows);
        assertEquals(1, summaryRows);
    }
}
