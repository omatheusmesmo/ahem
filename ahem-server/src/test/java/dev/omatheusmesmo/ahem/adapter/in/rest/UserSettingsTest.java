package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UserSettingsTest {

    private static final String PATH = "/api/v1/me/settings";

    @Test
    void eachUserHasTheirOwnSettingsAndAWebhookCannotReachInsideTheNetwork() {
        TestUser first = TestUsers.create("approver");
        TestUser second = TestUsers.create("approver");
        String firstToken = first.authorize("approver").accessToken();
        String secondToken = second.authorize("approver").accessToken();

        for (String inside : List.of("http://93.184.216.34/hook", "https://127.0.0.1/hook",
                "https://10.0.0.8/hook", "https://169.254.169.254/latest", "https://[::1]/hook",
                "https://100.64.0.1/hook")) {
            withBearer(firstToken).header("X-Ahem-Totp", first.freshCode()).contentType("application/json")
                    .body(Map.of("webhookUrl", inside))
                    .when().put(PATH)
                    .then().statusCode(422)
                    .contentType("application/problem+json");
        }

        withBearer(firstToken).header("X-Ahem-Totp", first.freshCode()).contentType("application/json")
                .body(Map.of("webhookUrl", "https://93.184.216.34/hook-path", "xMonthlyBudgetUsd", 7))
                .when().put(PATH)
                .then().statusCode(200)
                .body("webhookConfigured", equalTo(true))
                .body("xMonthlyBudgetUsd", equalTo(7))
                .body(not(containsString("hook-path")));
        withBearer(secondToken).when().get(PATH)
                .then().statusCode(200)
                .body("webhookConfigured", equalTo(false))
                .body("xMonthlyBudgetUsd", nullValue());
    }
}
