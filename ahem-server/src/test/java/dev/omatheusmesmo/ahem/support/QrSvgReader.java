package dev.omatheusmesmo.ahem.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.zxing.ChecksumException;
import com.google.zxing.FormatException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.DecoderResult;
import com.google.zxing.qrcode.decoder.Decoder;

/**
 * Reads the inline QR SVG back into its module matrix and decodes it with ZXing, a decoder that shares no code with
 * the encoder. The symbol must be upright, keep a quiet zone of four modules and need no error correction.
 */
public final class QrSvgReader {

    private static final int QUIET_ZONE = 4;
    private static final Pattern VIEW_BOX = Pattern.compile("viewBox=\"0 0 (\\d+) \\1\"");
    private static final Pattern MODULE = Pattern.compile("M(\\d+),(\\d+)h1v1h-1z");

    private QrSvgReader() {
    }

    public static String decode(String html) {
        Matcher viewBox = VIEW_BOX.matcher(html);
        assertTrue(viewBox.find(), "No square viewBox");
        int size = Integer.parseInt(viewBox.group(1)) - QUIET_ZONE * 2;
        BitMatrix modules = new BitMatrix(size);
        Matcher module = MODULE.matcher(html);
        while (module.find()) {
            int x = Integer.parseInt(module.group(1)) - QUIET_ZONE;
            int y = Integer.parseInt(module.group(2)) - QUIET_ZONE;
            assertTrue(x >= 0 && x < size && y >= 0 && y < size, "Module inside the quiet zone");
            modules.set(x, y);
        }
        try {
            DecoderResult result = new Decoder().decode(modules);
            assertNull(result.getOther(), "The symbol only decodes mirrored");
            assertEquals(0, result.getErrorsCorrected());
            return result.getText();
        } catch (ChecksumException | FormatException unreadable) {
            throw new AssertionError("The QR code does not decode", unreadable);
        }
    }
}
