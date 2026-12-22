package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.LinkedHashMap;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Keeps the bucket store to four entries, far fewer than the addresses a test uses, so that the instance-wide
 * limits are shown to hold while buckets are evicted. The login and OAuth callback instance limits and the daily
 * registration cap are lowered so that the tests stay short.
 */
public class RateLimitBoundedStoreTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("quarkus.http.proxy.proxy-address-forwarding", "true");
        overrides.put("quarkus.http.proxy.allow-x-forwarded", "true");
        overrides.put("quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1");
        overrides.put("quarkus.http.proxy.x-forwarded-for-index", "1");
        overrides.put("quarkus.rate-limiter.max-size", "4");
        overrides.put("ahem.security.rate-limit.login-instance-per-minute", "5");
        overrides.put("ahem.security.rate-limit.oauth-callback-instance-per-minute", "5");
        overrides.put("ahem.security.rate-limit.oauth-register-per-day", "3");
        return overrides;
    }
}
