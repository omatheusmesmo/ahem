package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Keeps proxy forwarding at its default (off) and lowers the login limit so a test can observe the
 * rate-limit bucket without running a long chain of password hashes.
 */
public class ProxyForwardingDisabledTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("ahem.security.rate-limit.login-per-minute", "3");
    }
}
