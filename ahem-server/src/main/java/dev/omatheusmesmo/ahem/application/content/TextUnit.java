package dev.omatheusmesmo.ahem.application.content;

/**
 * How a network counts the length of a text.
 */
public enum TextUnit {
    X_WEIGHTED,
    UTF16_UNITS,
    CODE_POINTS;

    public int measure(String text) {
        return switch (this) {
            case X_WEIGHTED -> XTextLength.length(text);
            case UTF16_UNITS -> text.length();
            case CODE_POINTS -> text.codePointCount(0, text.length());
        };
    }
}
