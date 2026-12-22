package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.omatheusmesmo.ahem.support.QrSvgReader;

class QrSvgGeneratorTest {

    private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
    private static final int USERNAME_MAX_LENGTH = 128;

    static Stream<String> usernames() {
        return Stream.of("admin", "a".repeat(USERNAME_MAX_LENGTH), "\uD83D\uDC25".repeat(USERNAME_MAX_LENGTH));
    }

    @ParameterizedTest
    @MethodSource("usernames")
    void symbolDecodesToTheEnrolmentUri(String username) {
        String uri = TotpCodec.otpauthUri("Ahem", username, SECRET);

        assertEquals(uri, QrSvgReader.decode(QrSvgGenerator.toSvg(uri)));
    }

    @Test
    void svgKeepsClassAndColoursAndNeedsNoScriptOrStyle() {
        String svg = QrSvgGenerator.toSvg(TotpCodec.otpauthUri("Ahem", "admin", SECRET));

        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("class=\"qr-svg\""));
        assertTrue(svg.contains("fill=\"#ffffff\""));
        assertTrue(svg.contains("fill=\"#1d1522\""));
        assertTrue(svg.endsWith("</svg>"));
        assertFalse(svg.contains("<script"));
        assertFalse(svg.contains("style="));
    }
}
