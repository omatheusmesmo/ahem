package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link WebStepUpIntegrationTestProfile} on a database of its own, so that enrolling the administrator here uses
 * none of the recovery codes of the other step-up tests.
 */
public class UiAdminStepUpTestProfile extends WebStepUpIntegrationTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("quarkus.datasource.devservices.db-name", "ahem_ui_admin_step_up");
        return overrides;
    }
}
