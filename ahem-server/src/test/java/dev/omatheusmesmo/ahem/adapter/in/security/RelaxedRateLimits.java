package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The rate limits that every test runs with, so that the tests share one packaged application without hitting the
 * production limits. {@code SecurityTestResource} applies them to every test, in unit
 * tests and in integration tests. A test that needs the production limits, or stricter ones, declares them in its
 * {@code QuarkusTestProfile}, which replaces these values. The production defaults in {@code application.properties}
 * are unchanged.
 */
public final class RelaxedRateLimits {

    private static final String PREFIX = "ahem.security.rate-limit.";
    private static final String RELAXED = "100000";
    private static final List<String> KEYS = List.of(
            "login-per-minute",
            "login-instance-per-minute",
            "ui-anonymous-per-minute",
            "oauth-token-per-minute",
            "oauth-token-instance-per-minute",
            "oauth-device-per-minute",
            "oauth-device-instance-per-minute",
            "device-code-per-minute",
            "device-code-instance-per-minute",
            "oauth-revoke-per-minute",
            "oauth-revoke-instance-per-minute",
            "oauth-register-per-minute",
            "oauth-register-instance-per-minute",
            "oauth-register-per-day",
            "oauth-callback-per-minute",
            "oauth-callback-instance-per-minute",
            "oauth-metadata-per-minute",
            "public-media-invalid-per-minute",
            "public-media-invalid-instance-per-minute",
            "api-401-per-minute",
            "api-401-instance-per-minute",
            "api-authenticated-per-minute",
            "api-authenticated-instance-per-minute",
            "audit-instance-per-window",
            "totp-confirm-per-minute");

    private RelaxedRateLimits() {
    }

    public static Map<String, String> overrides() {
        Map<String, String> overrides = new HashMap<>();
        for (String key : KEYS) {
            overrides.put(PREFIX + key, RELAXED);
        }
        return overrides;
    }
}
