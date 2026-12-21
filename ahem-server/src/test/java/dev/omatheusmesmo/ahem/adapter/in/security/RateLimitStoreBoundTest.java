package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.uniqueIpv4;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.github.bucket4j.caffeine.CaffeineProxyManager;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * Checks the store bound on the in-JVM proxy manager. The integration variant cannot reach the bean, so the
 * bound is tested here only; the instance limits are tested in {@link RateLimitBoundedStoreTest}.
 */
@QuarkusTest
@TestProfile(RateLimitBoundedStoreTestProfile.class)
class RateLimitStoreBoundTest {

    private static final long MAX_ENTRIES = 4L;

    @Inject
    ProxyManager<String> proxyManager;

    @Test
    void theBucketStoreNeverHoldsMoreEntriesThanItsConfiguredMaximum() {
        for (int request = 1; request <= 40; request++) {
            given()
                    .header("X-Forwarded-For", RateLimitClients.forwardedFor(uniqueIpv4()))
                    .when().get("/public/media/not-a-valid-token/file.jpg")
                    .then().extract().statusCode();
        }
        CaffeineProxyManager<String> manager = assertInstanceOf(CaffeineProxyManager.class,
                ClientProxy.unwrap(proxyManager));
        manager.getCache().cleanUp();
        assertTrue(manager.getCache().estimatedSize() <= MAX_ENTRIES,
                "The store holds " + manager.getCache().estimatedSize() + " entries");
    }
}
