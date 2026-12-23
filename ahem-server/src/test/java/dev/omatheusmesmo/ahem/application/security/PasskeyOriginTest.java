package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasskeyOriginTest {

    @ParameterizedTest
    @ValueSource(strings = { "https://ahem.example.com", "https://orangepi.tail1234.ts.net:8443",
            "https://xn--bcher-kva.example", "https://localhost", "http://localhost", "http://localhost:8080" })
    void accepts(String origin) {
        assertDoesNotThrow(() -> verify(origin));
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://ahem.example.com", "http://127.0.0.1:8080", "https://192.168.1.10",
            "https://0x7f000001", "https://[::1]", "https://ahem.example.com/", "https://ahem.example.com/ui",
            "https://ahem.example.com?a=b", "https://user@ahem.example.com", "https://Ahem.example.com",
            "https://ahem..example.com", "https://-ahem.example.com", "https://ahem.example.com.",
            "https://ahem.example.com:443", "http://localhost:80", "https://ahem.example.com:0",
            "https://ahem.example.com:65536", "ahem.example.com", "ftp://ahem.example.com",
            "https://a.example.com,https://b.example.com" })
    void refuses(String origin) {
        assertThrows(IllegalStateException.class, () -> verify(origin));
    }

    @Test
    void acceptsNoOrigin() {
        assertDoesNotThrow(() -> PasskeyOrigin.verify(Optional.empty(), List.of(), Optional.empty()));
    }

    @Test
    void refusesAnExtensionOriginOfItsOwn() {
        Optional<String> origin = Optional.of("https://ahem.example.com");
        List<String> other = List.of("https://other.example.com");

        assertThrows(IllegalStateException.class, () -> PasskeyOrigin.verify(origin, other, Optional.empty()));
        assertThrows(IllegalStateException.class,
                () -> PasskeyOrigin.verify(Optional.empty(), other, Optional.empty()));
    }

    @Test
    void refusesARelyingPartyIdOfItsOwn() {
        Optional<String> origin = Optional.of("https://ahem.example.com");
        Optional<String> relyingPartyId = Optional.of("example.com");

        assertThrows(IllegalStateException.class,
                () -> PasskeyOrigin.verify(origin, List.of(origin.get()), relyingPartyId));
    }

    private static void verify(String origin) {
        PasskeyOrigin.verify(Optional.of(origin), List.of(origin), Optional.empty());
    }
}
