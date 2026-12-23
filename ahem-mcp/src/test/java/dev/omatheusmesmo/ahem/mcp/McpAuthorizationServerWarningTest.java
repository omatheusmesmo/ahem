package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class McpAuthorizationServerWarningTest {

    private static final String NOT_HTTPS = "not an https address";
    private static final String NO_DOT = "has no dot";

    @ParameterizedTest
    @ValueSource(strings = { "https://ahem.example.com", "HTTPS://ahem.example.com:8443/ahem/", "https://[::1]:8443",
            "https://localhost:8443", "https://192.168.1.10" })
    void saysNothingForAnHttpsAddressThatIsNotASingleLabelName(String url) {
        assertTrue(McpAuthorizationServerWarning.warning(url).isEmpty(), url);
    }

    @Test
    void namesBothProblemsOfAContainerAddress() {
        String message = McpAuthorizationServerWarning.warning("http://ahem:8080").orElseThrow();

        assertTrue(message.contains(NOT_HTTPS), message);
        assertTrue(message.contains(NO_DOT), message);
        assertTrue(message.contains("AHEM_MCP_API_URL"), message);
    }

    @Test
    void flagsASingleLabelNameEvenOverHttps() {
        String message = McpAuthorizationServerWarning.warning("https://ahem").orElseThrow();

        assertTrue(message.contains(NO_DOT), message);
        assertFalse(message.contains(NOT_HTTPS), message);
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://ahem.example.com", "http://localhost:8080", "http://[::1]:8080", "ahem:8080" })
    void flagsOnlyTheSchemeWhenTheHostIsNotASingleLabelName(String url) {
        String message = McpAuthorizationServerWarning.warning(url).orElseThrow();

        assertTrue(message.contains(NOT_HTTPS), message);
        assertFalse(message.contains(NO_DOT), message);
    }

    @Test
    void flagsAValueThatIsNotAUrlWithoutRepeatingIt() {
        String message = McpAuthorizationServerWarning.warning("http://user:secret@bad host").orElseThrow();

        assertTrue(message.contains("not a valid URL"), message);
        assertFalse(message.contains("secret"), message);
    }
}
