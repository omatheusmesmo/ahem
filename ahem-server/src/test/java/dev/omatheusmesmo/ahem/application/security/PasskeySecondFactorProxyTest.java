package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyIdentity;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PasskeySecondFactorProxyTest {

    @Inject
    AppUserService service;

    @Inject
    AppUserRepository users;

    @Test
    void thePasskeyOfAnotherProxyIdentityIsRefusedWithoutCountingAgainstTheAccount() {
        TestUser alice = TestUsers.create("approver");
        TestUser mallory = TestUsers.create("approver");

        boolean refused = service.verifyPasskeySecondFactor(alice.id(), Optional.empty(), "203.0.113.7",
                Optional.of(new ProxyIdentity(Optional.of(mallory.email()), Optional.empty()))).isEmpty();

        assertTrue(refused);
        assertEquals(0, Rows.across(() -> QuarkusTransaction.requiringNew()
                .call(() -> users.findById(alice.id()).orElseThrow().failedAttempts())));
        assertTrue(ApiKeys.asAdmin().queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath()
                .getList("findAll { it.action == 'LOGIN_PROXY_MISMATCH' }.target", String.class)
                .contains("passkey proxy=" + mallory.email()));
    }
}
