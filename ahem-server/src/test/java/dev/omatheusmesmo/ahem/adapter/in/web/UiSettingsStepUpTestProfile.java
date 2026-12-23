package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link UiSettingsStepUpIntegrationTestProfile} on a database of its own.
 */
public class UiSettingsStepUpTestProfile extends UiSettingsStepUpIntegrationTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("quarkus.datasource.devservices.db-name", "ahem_ui_settings_step_up");
        return overrides;
    }
}
