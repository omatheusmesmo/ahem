package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The production defaults with a small whole-instance budget of 401 responses. It has its own profile because that
 * budget is shared by every address, so a test that empties it would change the answers of its neighbours.
 */
public class RateLimitInstanceUnauthorizedTestProfile extends RateLimitDefaultsTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new LinkedHashMap<>(super.getConfigOverrides());
        overrides.put("ahem.security.rate-limit.api-401-instance-per-minute", "3");
        return overrides;
    }
}
