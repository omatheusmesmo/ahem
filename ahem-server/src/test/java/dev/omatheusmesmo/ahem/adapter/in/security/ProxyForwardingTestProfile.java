package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Trusts the loopback peer and selects the rightmost X-Forwarded-For value, as a proxy that appends
 * the real client address does. Rate limits are lowered so the tests stay short.
 */
public class ProxyForwardingTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "quarkus.http.proxy.proxy-address-forwarding", "true",
                "quarkus.http.proxy.allow-x-forwarded", "true",
                "quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1",
                "quarkus.http.proxy.x-forwarded-for-index", "1",
                "ahem.security.rate-limit.login-per-minute", "2",
                "ahem.security.rate-limit.oauth-callback-per-minute", "2",
                "ahem.oauth-server.registration-rate-limit-per-minute", "2");
    }
}
