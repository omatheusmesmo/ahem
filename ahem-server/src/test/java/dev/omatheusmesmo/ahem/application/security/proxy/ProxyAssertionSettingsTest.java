package dev.omatheusmesmo.ahem.application.security.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ProxyAssertionSettingsTest {

    private static final String ISSUER = "https://example.cloudflareaccess.com";

    private record Config(boolean enabled, Optional<String> issuer, Optional<List<String>> audiences,
            Optional<URI> jwksUri, List<String> paths, Optional<String> adminEmail, Duration hardMaxAge)
            implements
                ProxyAssertionConfig {

        @Override
        public Duration clockSkew() {
            return Duration.ofSeconds(30);
        }

        @Override
        public Duration fetchTimeout() {
            return Duration.ofSeconds(5);
        }

        @Override
        public Duration minRefreshInterval() {
            return Duration.ofSeconds(30);
        }

        @Override
        public Duration keysMaxAge() {
            return Duration.ofHours(1);
        }

        @Override
        public Duration keysHardMaxAge() {
            return hardMaxAge;
        }
    }

    private static Config config(String issuer, List<String> audiences, List<String> paths, String adminEmail) {
        return new Config(true, Optional.ofNullable(issuer), Optional.ofNullable(audiences), Optional.empty(), paths,
                Optional.ofNullable(adminEmail), Duration.ofHours(24));
    }

    private static Config configWithHardMaxAge(Duration hardMaxAge) {
        return new Config(true, Optional.of(ISSUER), Optional.of(List.of("a")), Optional.empty(), List.of("/ui/*"),
                Optional.empty(), hardMaxAge);
    }

    @Test
    void nothingIsRequiredWhileDisabled() {
        ProxyAssertionSettings settings = ProxyAssertionSettings.from(new Config(false, Optional.empty(),
                Optional.empty(), Optional.empty(), List.of("relative"), Optional.of("not-an-address"), Duration.ZERO));

        assertFalse(settings.enabled());
    }

    @Test
    void theKeysAreReadFromTheIssuerByDefault() {
        ProxyAssertionSettings settings = ProxyAssertionSettings
                .from(config(ISSUER + "/", List.of(" a ", ""), List.of("/ui/*"), null));

        assertEquals(ISSUER, settings.issuer());
        assertEquals(Set.of("a"), settings.audiences());
        assertEquals(URI.create(ISSUER + "/cdn-cgi/access/certs"), settings.jwksUri());
    }

    @Test
    void aMissingKeyIsNamed() {
        assertRefused(config(null, List.of("a"), List.of("/ui/*"), null), "ahem.security.proxy-assertion.issuer");
        assertRefused(config(ISSUER, null, List.of("/ui/*"), null), "ahem.security.proxy-assertion.audiences");
        assertRefused(config(ISSUER, List.of(" "), List.of("/ui/*"), null),
                "ahem.security.proxy-assertion.audiences");
    }

    @Test
    void aValueIsNeverRepeatedInTheError() {
        String message = assertRefused(config("http://issuer.example.com", List.of("a"), List.of("/ui/*"), null),
                "ahem.security.proxy-assertion.issuer");

        assertFalse(message.contains("issuer.example.com"));
    }

    @Test
    void theBoundAddressNeedsTheSignInPathsToBeProtected() {
        assertRefused(config(ISSUER, List.of("a"), List.of("/api/*"), "owner@example.com"),
                "ahem.security.proxy-assertion.paths");
        assertRefused(config(ISSUER, List.of("a"), List.of("/ui/*"), "owner"),
                "ahem.security.proxy-assertion.admin-email");
        assertRefused(config(ISSUER, List.of("a"), List.of("ui/*"), null), "ahem.security.proxy-assertion.paths");
    }

    @Test
    void theHardMaximumAgeOfTheKeysIsBoundedOnBothSides() {
        assertRefused(configWithHardMaxAge(Duration.ofMinutes(59)),
                "ahem.security.proxy-assertion.keys-hard-max-age");
        assertRefused(configWithHardMaxAge(Duration.ofDays(8)), "ahem.security.proxy-assertion.keys-hard-max-age");
        assertEquals(Duration.ofHours(1),
                ProxyAssertionSettings.from(configWithHardMaxAge(Duration.ofHours(1))).keysHardMaxAge());
    }

    private static String assertRefused(ProxyAssertionConfig config, String key) {
        String message = assertThrows(IllegalStateException.class, () -> ProxyAssertionSettings.from(config))
                .getMessage();
        assertTrue(message.startsWith(key + " "), message);
        return message;
    }
}
