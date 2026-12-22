package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * Unit test only: the packaged application cannot be asked for its configuration. It proves two things about
 * {@link RateLimitDefaultsTestProfile}: its values are the production values of {@code application.properties}, and
 * they replace the relaxed values of {@code SecurityTestResource} in the running application. The file is read from
 * the module directory, which is the working directory of the unit tests.
 */
@QuarkusTest
@TestProfile(RateLimitDefaultsTestProfile.class)
class RateLimitDefaultsConfigTest {

    private static final String PREFIX = "ahem.security.rate-limit.";
    private static final Path PRODUCTION_PROPERTIES = Path.of("src/main/resources/application.properties");

    @Test
    void profileValuesAreTheProductionDefaults() throws IOException {
        Properties production = new Properties();
        try (InputStream in = Files.newInputStream(PRODUCTION_PROPERTIES)) {
            production.load(in);
        }
        Map<String, String> overrides = rateLimitOverrides();
        assertFalse(overrides.isEmpty());
        overrides.forEach((key, value) -> assertEquals(production.getProperty(key), value, key));
    }

    @Test
    void profileValuesReplaceTheRelaxedTestValues() {
        Map<String, String> overrides = rateLimitOverrides();
        assertFalse(overrides.isEmpty());
        overrides.forEach((key, value) -> assertEquals(value, ConfigProvider.getConfig().getValue(key, String.class), key));
    }

    private static Map<String, String> rateLimitOverrides() {
        return new RateLimitDefaultsTestProfile().getConfigOverrides().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(PREFIX))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
