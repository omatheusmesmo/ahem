package dev.omatheusmesmo.ahem.application.content;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Computes effective X post character length where every {@code http://} or {@code https://} URL
 * counts as 23 characters per X's t.co wrapping rule.
 */
public final class XTextLength {

    public static final int MAX_LENGTH = 280;
    public static final int URL_WEIGHT = 23;
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");

    private XTextLength() {
    }

    public static boolean containsUrl(String text) {
        return text != null && !text.isEmpty() && URL_PATTERN.matcher(text).find();
    }

    public static int length(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        Matcher matcher = URL_PATTERN.matcher(text);
        int total = 0;
        int lastEnd = 0;
        while (matcher.find()) {
            total += matcher.start() - lastEnd;
            total += URL_WEIGHT;
            lastEnd = matcher.end();
        }
        total += text.length() - lastEnd;
        return total;
    }
}
