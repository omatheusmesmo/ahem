package dev.omatheusmesmo.ahem.application.content;

/**
 * Escapes commentary for LinkedIn Posts API "little" text syntax.
 */
public final class LinkedInCommentaryEscaper {

    private static final String RESERVED = "\\|{}@[]()<>#*_~";

    private LinkedInCommentaryEscaper() {
    }

    public static String escape(String commentary) {
        if (commentary == null || commentary.isEmpty()) {
            return commentary;
        }
        StringBuilder out = new StringBuilder(commentary.length() + 16);
        for (int i = 0; i < commentary.length(); i++) {
            char c = commentary.charAt(i);
            if (RESERVED.indexOf(c) >= 0) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }
}
