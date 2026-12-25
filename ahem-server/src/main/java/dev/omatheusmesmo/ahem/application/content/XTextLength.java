package dev.omatheusmesmo.ahem.application.content;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Weighted length of an X post, following the version 3 configuration of twitter-text: the text is
 * counted in Unicode Normalization Form C, every {@code http://} or {@code https://} URL counts as 23,
 * an emoji sequence counts as 2 whatever it is made of, code points of the Latin and general
 * punctuation ranges count as 1 and everything else, CJK included, counts as 2.
 */
public final class XTextLength {

    public static final int MAX_LENGTH = 280;
    public static final int LONG_POST_MAX_LENGTH = 25_000;
    public static final int URL_WEIGHT = 23;

    private static final int LIGHT_WEIGHT = 1;
    private static final int DEFAULT_WEIGHT = 2;
    private static final int EMOJI_PRESENTATION_SELECTOR = 0xFE0F;
    private static final int KEYCAP_MARK = 0x20E3;
    private static final String TRAILING_PUNCTUATION = ".,;:!?'\")]}>";
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[\\x21-\\x7E]++");
    private static final Pattern GRAPHEME = Pattern.compile("\\X");

    private XTextLength() {
    }

    /** The limit of one post for an account with or without long posts (X Premium). */
    public static int maxLength(boolean longPosts) {
        return longPosts ? LONG_POST_MAX_LENGTH : MAX_LENGTH;
    }

    public static boolean containsUrl(String text) {
        return text != null && !text.isEmpty() && URL_PATTERN.matcher(text).find();
    }

    public static int length(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
        Matcher url = URL_PATTERN.matcher(composed);
        int total = 0;
        int counted = 0;
        while (url.find()) {
            total += plainLength(composed.substring(counted, url.start()));
            total += URL_WEIGHT;
            counted = urlEnd(composed, url.start(), url.end());
        }
        return total + plainLength(composed.substring(counted));
    }

    private static int urlEnd(String text, int start, int end) {
        int last = end;
        while (last > start && TRAILING_PUNCTUATION.indexOf(text.charAt(last - 1)) >= 0) {
            last--;
        }
        return last;
    }

    private static int plainLength(String text) {
        Matcher grapheme = GRAPHEME.matcher(text);
        int total = 0;
        while (grapheme.find()) {
            String cluster = grapheme.group();
            total += isEmoji(cluster) ? DEFAULT_WEIGHT
                    : cluster.codePoints().map(XTextLength::weight).sum();
        }
        return total;
    }

    private static boolean isEmoji(String cluster) {
        return cluster.codePoints().anyMatch(codePoint -> codePoint == KEYCAP_MARK
                || Character.isEmojiPresentation(codePoint))
                || (cluster.indexOf(EMOJI_PRESENTATION_SELECTOR) >= 0
                        && cluster.codePoints().anyMatch(Character::isExtendedPictographic));
    }

    private static int weight(int codePoint) {
        boolean light = codePoint <= 4351
                || codePoint >= 8192 && codePoint <= 8205
                || codePoint >= 8208 && codePoint <= 8223
                || codePoint >= 8242 && codePoint <= 8247;
        return light ? LIGHT_WEIGHT : DEFAULT_WEIGHT;
    }
}
