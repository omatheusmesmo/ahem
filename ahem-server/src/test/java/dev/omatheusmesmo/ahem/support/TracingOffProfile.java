package dev.omatheusmesmo.ahem.support;

import java.util.List;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * A collector is configured and tracing is left at its default.
 */
public class TracingOffProfile implements QuarkusTestProfile {

    public static final JsonLog LOG = new JsonLog("tracing-off");

    @Override
    public Map<String, String> getConfigOverrides() {
        return LOG.configuration();
    }

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(CollectorStubResource.class));
    }
}
