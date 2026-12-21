package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Proxy forwarding stays at its default (off), so every request is attributed to the connection peer. The login rate limit
 * is raised so that only the lockout throttle can refuse a password guess in the test.
 */
public class LockoutWithoutProxyTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.lockout.max-attempts", "5",
                "ahem.security.lockout.duration", "PT5M",
                "ahem.security.lockout.base-delay", "PT0S",
                "ahem.security.rate-limit.login-per-minute", "100");
    }
}
