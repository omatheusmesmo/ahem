package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Turns proxy forwarding on but lists only an address the test client never connects from, so Quarkus
 * must ignore every forwarded header the test client sends. The login limit is lowered so the tests stay short.
 */
public class UntrustedProxyTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "quarkus.http.proxy.proxy-address-forwarding", "true",
                "quarkus.http.proxy.allow-x-forwarded", "true",
                "quarkus.http.proxy.trusted-proxies", "10.9.9.9",
                "quarkus.http.proxy.x-forwarded-for-index", "1",
                "ahem.security.rate-limit.login-per-minute", "3");
    }
}
