package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Same as {@link WebSessionAddressTestProfile}, without a database name: the packaged application is built once, so
 * its datasource name cannot differ per test class.
 */
public class WebSessionAddressIntegrationTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "quarkus.http.proxy.proxy-address-forwarding", "true",
                "quarkus.http.proxy.allow-x-forwarded", "true",
                "quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1",
                "quarkus.http.proxy.x-forwarded-for-index", "1",
                "quarkus.scheduler.enabled", "false");
    }
}
