package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class QrSvgGeneratorTest {

    @Test
    void generatesValidInlineSvgWithFinderPatternsForOtpauthUri() {
        String uri = TotpCodec.otpauthUri("Ahem", "admin", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        boolean[][] matrix = QrSvgGenerator.encode(uri);
        int size = matrix.length;
        assertTrue(size >= 21 && (size - 17) % 4 == 0);
        assertTrue(matrix[0][0]);
        assertTrue(matrix[3][3]);
        assertTrue(matrix[0][size - 1]);
        assertTrue(matrix[size - 1][0]);

        String svg = QrSvgGenerator.toSvg(uri);
        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("viewBox=\"0 0 "));
        assertTrue(svg.contains("<path "));
        assertTrue(svg.endsWith("</svg>"));
        assertFalse(svg.contains("<script"));
        assertFalse(svg.contains("style="));
    }
}
