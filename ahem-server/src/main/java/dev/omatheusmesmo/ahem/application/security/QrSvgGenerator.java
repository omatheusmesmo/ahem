package dev.omatheusmesmo.ahem.application.security;

import io.nayuki.qrcodegen.QrCode;

/**
 * Renders a QR code as inline SVG that the UI content security policy accepts: no script and no style attribute.
 */
public final class QrSvgGenerator {

    private static final int QUIET_ZONE = 4;

    private QrSvgGenerator() {
    }

    public static String toSvg(String text) {
        QrCode qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int viewSize = qr.size + QUIET_ZONE * 2;
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < qr.size; y++) {
            for (int x = 0; x < qr.size; x++) {
                if (qr.getModule(x, y)) {
                    path.append('M').append(x + QUIET_ZONE).append(',').append(y + QUIET_ZONE)
                            .append("h1v1h-1z");
                }
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" class=\"qr-svg\" viewBox=\"0 0 "
                + viewSize + " " + viewSize
                + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"TOTP QR code\">"
                + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>"
                + "<path fill=\"#1d1522\" d=\"" + path + "\"/>"
                + "</svg>";
    }
}
