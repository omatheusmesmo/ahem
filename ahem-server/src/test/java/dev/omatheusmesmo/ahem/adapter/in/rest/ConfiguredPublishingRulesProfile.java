package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class ConfiguredPublishingRulesProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.calendar.min-lead-time", "42m",
                "ahem.calendar.slots.x", "07:45",
                "ahem.calendar.rules.format-mix", "OFF",
                "ahem.publishing.network-daily-caps.x", "7");
    }
}
