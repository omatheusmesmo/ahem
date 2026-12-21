package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.LinkedHashMap;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * One sign-in per address, and three refusal rows for the whole instance in each audit window, so that the
 * instance-wide cap on refusal audit rows is reached by a few addresses.
 */
public class RateLimitAuditCapTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("quarkus.http.proxy.proxy-address-forwarding", "true");
        overrides.put("quarkus.http.proxy.allow-x-forwarded", "true");
        overrides.put("quarkus.http.proxy.trusted-proxies", "127.0.0.1,::1");
        overrides.put("quarkus.http.proxy.x-forwarded-for-index", "1");
        overrides.put("ahem.security.rate-limit.login-per-minute", "1");
        overrides.put("ahem.security.rate-limit.audit-instance-per-window", "3");
        return overrides;
    }
}
