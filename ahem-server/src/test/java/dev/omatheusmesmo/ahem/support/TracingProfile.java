package dev.omatheusmesmo.ahem.support;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Tracing on, sent to {@link CollectorStubResource}, with a copy of the JSON log.
 */
public class TracingProfile implements QuarkusTestProfile {

    public static final JsonLog LOG = new JsonLog("tracing");

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(LOG.configuration());
        overrides.put("AHEM_TRACING_ENABLED", "true");
        return overrides;
    }

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(CollectorStubResource.class));
    }
}
