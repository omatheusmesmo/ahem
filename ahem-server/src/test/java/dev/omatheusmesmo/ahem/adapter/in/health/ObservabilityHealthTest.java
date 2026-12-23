package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import java.net.URL;
import java.time.Instant;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ObservabilityHealthTest {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @TestHTTPResource(value = "/health/live", management = true)
    URL liveness;

    @TestHTTPResource(value = "/health/group/accounts", management = true)
    URL accountsGroup;

    @TestHTTPResource(value = "/health/group/networks", management = true)
    URL networksGroup;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    EntityManager entityManager;

    @Inject
    OwnerScope scope;

    @Test
    void readinessIncludesMediaRootAndVaultKey() {
        given()
                .when().get(readiness)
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
                .when().get(liveness)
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
        UUID owner = Owners.admin();
        scope.actingAs(owner, () -> accounts.save(new SocialAccount(accountId, owner, Network.X, "ext-" + accountId,
                handle, "Needs Reauth", AccountStatus.NEEDS_REAUTH, now, now)));
        try {
            given()
                    .when().get(accountsGroup)
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("UP"))
                    .body("checks.find { it.name == 'Connected accounts' }.status", equalTo("UP"))
                    .body("checks.find { it.name == 'Connected accounts' }.data.needsReauthCount", greaterThanOrEqualTo(1))
                    .body(not(containsString(handle)));

            given()
                    .when().get(readiness)
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("UP"));
        } finally {
            scope.actingAs(owner, () -> QuarkusTransaction.requiringNew().call(() -> entityManager
                    .createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", accountId)
                    .executeUpdate()));
        }
    }

    @Test
    void networksHealthGroupListsAllNetworks() {
        given()
                .when().get(networksGroup)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.x", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.linkedin", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.instagram", equalTo("CLOSED"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.youtube", equalTo("CLOSED"));
    }
}
