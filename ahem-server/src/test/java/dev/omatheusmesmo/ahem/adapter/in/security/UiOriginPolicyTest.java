package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class UiOriginPolicyTest {

    private static final List<UiOriginPolicy.Origin> OWN = List.of(UiOriginPolicy.of("https", "ahem.example.com", -1));

    @Test
    void crossSiteFetchMetadataIsRefusedForStateChangingUiRequests() {
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/j_security_check", "cross-site", null, OWN));
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/login/totp", "CROSS-SITE", null, OWN));
    }

    @Test
    void foreignOriginIsRefusedAndNullOriginIsTreatedAsForeign() {
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/j_security_check", null, "https://evil.example", OWN));
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/j_security_check", null, "null", OWN));
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/j_security_check", "same-origin", "http://ahem.example.com", OWN));
    }

    @Test
    void ownOriginIsAllowedWhateverTheCaseOrDefaultPort() {
        assertTrue(UiOriginPolicy.allowed("POST", "/ui/j_security_check", "same-origin",
                "HTTPS://AHEM.example.com:443", OWN));
        assertTrue(UiOriginPolicy.allowed("POST", "/ui/logout", null, "https://ahem.example.com", OWN));
    }

    @Test
    void requestsWithoutEitherHeaderAreAllowed() {
        assertTrue(UiOriginPolicy.allowed("POST", "/ui/j_security_check", null, null, OWN));
    }

    @Test
    void safeMethodsAndNonUiPathsAreNeverRefused() {
        assertTrue(UiOriginPolicy.allowed("GET", "/ui/login", "cross-site", "https://evil.example", OWN));
        assertTrue(UiOriginPolicy.allowed("POST", "/api/v1/info", "cross-site", "https://evil.example", OWN));
    }

    @Test
    void portIsPartOfTheOrigin() {
        assertFalse(UiOriginPolicy.allowed("POST", "/ui/j_security_check", null, "http://localhost:8081",
                List.of(UiOriginPolicy.of("http", "localhost", 8080))));
    }
}
