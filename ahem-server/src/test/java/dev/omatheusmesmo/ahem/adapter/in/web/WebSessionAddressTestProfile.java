package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.HashMap;
import java.util.Map;

/**
 * TOTP on, the default step-up window, and a trusted proxy on loopback so that a request can come from another
 * address.
 */
public class WebSessionAddressTestProfile extends WebSessionAddressIntegrationTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("quarkus.datasource.devservices.db-name", "ahem_web_session_address");
        return overrides;
    }
}
