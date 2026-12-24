package dev.omatheusmesmo.ahem.application.notify;

/**
 * Makes a value that a person or a network chose safe to show in a chat message. The value becomes one inline code
 * span, where mentions and links are not interpreted: backticks, control and invisible formatting characters are
 * removed, angle brackets are replaced with look-alikes because Slack reads them even in code, and the value is cut
 * after {@value #MAX_LENGTH} characters.
 */
public final class ChatText {

    public static final int MAX_LENGTH = 120;

    private static final String CUT = "...";

    private ChatText() {
    }

    /**
     * @return the value as a code span, or {@code null} when nothing visible is left of it
     */
    public static String code(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder();
        value.codePoints().forEach(character -> append(cleaned, character));
        String visible = cleaned.toString().strip();
        if (visible.isEmpty()) {
            return null;
        }
        if (visible.codePointCount(0, visible.length()) > MAX_LENGTH) {
            visible = visible.substring(0, visible.offsetByCodePoints(0, MAX_LENGTH)) + CUT;
        }
        return "`" + visible + "`";
    }

    private static void append(StringBuilder cleaned, int character) {
        switch (Character.getType(character)) {
            case Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> cleaned.append(' ');
            case Character.FORMAT, Character.SURROGATE -> {
            }
            default -> {
                if (character == '<') {
                    cleaned.append('\u2039');
                } else if (character == '>') {
                    cleaned.append('\u203a');
                } else if (character != '`') {
                    cleaned.appendCodePoint(character);
                }
            }
        }
    }
}
