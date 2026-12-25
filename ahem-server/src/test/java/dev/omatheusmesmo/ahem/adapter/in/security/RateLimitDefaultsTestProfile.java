package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.LinkedHashMap;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Runs with the production rate-limit defaults, written out so that the relaxed values of
 * {@code SecurityTestResource} do not apply. A unit test asserts that these values equal the ones in
 * {@code application.properties} (RateLimitDefaultsConfigTest). Forwarded addresses are trusted from the loopback
 * peer, so each test chooses its own client address.
 */
public class RateLimitDefaultsTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("quarkus.http.proxy.proxy-address-forwarding", "true");
        overrides.put("quarkus.http.proxy.allow-x-forwarded", "true");
        overrides.put("quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1");
        overrides.put("quarkus.http.proxy.x-forwarded-for-index", "1");
        overrides.put("ahem.security.rate-limit.login-per-minute", "5");
        overrides.put("ahem.security.rate-limit.login-instance-per-minute", "50");
        overrides.put("ahem.security.rate-limit.ui-anonymous-per-minute", "30");
        overrides.put("ahem.security.rate-limit.oauth-token-per-minute", "10");
        overrides.put("ahem.security.rate-limit.oauth-token-instance-per-minute", "100");
        overrides.put("ahem.security.rate-limit.oauth-device-per-minute", "5");
        overrides.put("ahem.security.rate-limit.oauth-device-instance-per-minute", "30");
        overrides.put("ahem.security.rate-limit.device-code-per-minute", "10");
        overrides.put("ahem.security.rate-limit.device-code-instance-per-minute", "30");
        overrides.put("ahem.security.rate-limit.oauth-revoke-per-minute", "10");
        overrides.put("ahem.security.rate-limit.oauth-revoke-instance-per-minute", "100");
        overrides.put("ahem.security.rate-limit.oauth-register-per-minute", "3");
        overrides.put("ahem.security.rate-limit.oauth-register-instance-per-minute", "30");
        overrides.put("ahem.security.rate-limit.oauth-register-per-day", "50");
        overrides.put("ahem.security.rate-limit.oauth-callback-per-minute", "10");
        overrides.put("ahem.security.rate-limit.oauth-callback-instance-per-minute", "100");
        overrides.put("ahem.security.rate-limit.oauth-metadata-per-minute", "30");
        overrides.put("ahem.security.rate-limit.public-media-invalid-per-minute", "20");
        overrides.put("ahem.security.rate-limit.public-media-invalid-instance-per-minute", "200");
        overrides.put("ahem.security.rate-limit.api-401-per-minute", "10");
        overrides.put("ahem.security.rate-limit.api-401-instance-per-minute", "100");
        overrides.put("ahem.security.rate-limit.api-authenticated-per-minute", "300");
        overrides.put("ahem.security.rate-limit.api-authenticated-instance-per-minute", "3000");
        overrides.put("ahem.security.rate-limit.totp-confirm-per-minute", "5");
        return overrides;
    }
}
