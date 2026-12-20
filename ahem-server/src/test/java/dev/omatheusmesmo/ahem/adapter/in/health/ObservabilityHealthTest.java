package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import java.time.Instant;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ObservabilityHealthTest {

    @Inject
    SocialAccountRepository accounts;

    @Inject
    EntityManager entityManager;

    @Test
    void readinessIncludesMediaRootAndVaultKey() {
        given()
                .when().get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Media root writable' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.data.activeVersion", notNullValue());
    }

    @Test
    void livenessIncludesDispatcherHeartbeat() {
        given()
                .when().get("/q/health/live")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Dispatcher heartbeat' }.status", equalTo("UP"));
    }

    @Test
    void accountsHealthGroupReportsNeedsReauthWithoutFailingReadiness() {
        UUID accountId = UUID.randomUUID();
        String handle = "@reauth-" + accountId.toString().substring(0, 8);
        Instant now = Instant.now();
        accounts.save(new SocialAccount(accountId, Network.X, "ext-" + accountId, handle, "Needs Reauth",
                AccountStatus.NEEDS_REAUTH, now, now));
        try {
            given()
                    .when().get("/q/health/group/accounts")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("UP"))
                    .body("checks.find { it.name == 'Connected accounts' }.status", equalTo("UP"))
                    .body("checks.find { it.name == 'Connected accounts' }.data.accounts", containsString(handle));

            given()
                    .when().get("/q/health/ready")
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("UP"));
        } finally {
            QuarkusTransaction.requiringNew().run(() -> entityManager
                    .createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", accountId)
                    .executeUpdate());
        }
    }

    @Test
    void networksHealthGroupListsAllNetworks() {
        given()
                .when().get("/q/health/group/networks")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.x", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.linkedin", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.instagram", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.youtube", equalTo("CLOSED"));
    }
}
