package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Trusts the loopback peer as a proxy that appends the real client address, so each request names its own address in
 * the rightmost X-Forwarded-For position. The login rate limits keep the relaxed values of
 * {@code SecurityTestResource}, so the lockout throttle is what refuses the scenario.
 */
public class LoginLockoutTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "quarkus.http.proxy.proxy-address-forwarding", "true",
                "quarkus.http.proxy.allow-x-forwarded", "true",
                "quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1",
                "quarkus.http.proxy.x-forwarded-for-index", "1",
                "ahem.security.totp.required", "true",
                "ahem.security.lockout.max-attempts", "5",
                "ahem.security.lockout.duration", "PT5S",
                "ahem.security.lockout.base-delay", "PT0S");
    }
}
