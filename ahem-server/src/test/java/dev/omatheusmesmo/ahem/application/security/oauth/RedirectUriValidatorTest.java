package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class RedirectUriValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://app.example.com/oauth/callback",
            "http://127.0.0.1:8765/callback",
            "http://[::1]:8765/callback",
            "http://localhost:8765/callback",
            "http://LocalHost:8765/callback",
            "http://localhost/callback"
    })
    void allowsHttpsAndLoopbackHttpUris(String uri) {
        assertTrue(RedirectUriValidator.isAllowedForRegistration(uri));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "http://example.com/callback",
            "http://localhost.:8765/callback",
            "http://foo.localhost:8765/callback",
            "http://localhost.example.com:8765/callback",
            "http://127.0.0.1.example.com:8765/callback",
            "http://user@localhost:8765/callback",
            "http://localhost@example.com/callback",
            "http://localhost:8765/callback#frag",
            "https://app.example.com/callback#frag",
            "https://user:pass@app.example.com/callback",
            "javascript:alert(1)"
    })
    void rejectsDisallowedRegistrationUris(String uri) {
        assertFalse(RedirectUriValidator.isAllowedForRegistration(uri));
    }

    @Test
    void matchesLoopbackDynamicPortsWhileKeepingHostAndPathStrict() {
        List<String> registered = List.of("http://127.0.0.1:8765/callback", "http://[::1]:9000/cb");

        assertTrue(RedirectUriValidator.matchesRegistered(registered, "http://127.0.0.1:41234/callback"));
        assertTrue(RedirectUriValidator.matchesRegistered(registered, "http://[::1]:55123/cb"));
        assertFalse(RedirectUriValidator.matchesRegistered(registered, "http://127.0.0.1:41234/other"));
        assertFalse(RedirectUriValidator.matchesRegistered(registered, "http://[::1]:41234/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(registered, "https://127.0.0.1:41234/callback"));
    }

    @Test
    void matchesLocalhostOnAnyPortButNeverAcrossLoopbackHosts() {
        List<String> byName = List.of("http://localhost:8765/callback");
        List<String> byLiteral = List.of("http://127.0.0.1:8765/callback");

        assertTrue(RedirectUriValidator.matchesRegistered(byName, "http://localhost:41234/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(byName, "http://localhost:41234/other"));
        assertFalse(RedirectUriValidator.matchesRegistered(byName, "http://localhost.:41234/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(byName, "http://127.0.0.1:41234/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(byName, "http://[::1]:41234/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(byLiteral, "http://localhost:41234/callback"));
    }

    @Test
    void requiresExactMatchForHttpsUris() {
        List<String> registered = List.of("https://client.example.com/callback");

        assertTrue(RedirectUriValidator.matchesRegistered(registered, "https://client.example.com/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(registered, "https://client.example.com:8443/callback"));
        assertFalse(RedirectUriValidator.matchesRegistered(registered, "https://client.example.com/callback?extra=1"));
    }
}
