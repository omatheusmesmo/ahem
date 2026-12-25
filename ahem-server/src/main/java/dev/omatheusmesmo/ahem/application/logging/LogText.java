package dev.omatheusmesmo.ahem.application.logging;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Makes text safe to log, and to keep as the reason of a failure.
 */
public final class LogText {

    private static final String MASK = "[redacted]";

    private static final int MAX_FREE_TEXT = 300;
    private static final int MAX_FREE_TEXT_INPUT = 4000;
    private static final int MAX_STORED_REASON = 1000;
    private static final Pattern BODY = Pattern.compile("[{<].*", Pattern.DOTALL);
    private static final Pattern URL = Pattern.compile("(?i)(https?://[^/\\s\"'?#]++)[^\\s\"']++");
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9_+/=-]{40,}+");

    private static final Pattern UPLOAD_TICKET = Pattern.compile("(?i)(public/uploads/)[^/?\\s\"]++");

    private static final List<Redaction> REDACTIONS = List.of(
            new Redaction("(?i)(/public/media/)[^/?\\s\"]++", "$1" + MASK),
            new Redaction("(?i)(/public/uploads/)[^/?\\s\"]++", "$1" + MASK),
            new Redaction("\\b(ah(?:m|t|r|mi|code|dc)_)[A-Za-z0-9_-]{8,}+", "$1" + MASK),
            new Redaction("(?i)\\b(bearer\\s{1,3})[A-Za-z0-9._~+/=-]{16,}+", "$1" + MASK),
            new Redaction("\\beyJ[A-Za-z0-9_-]{8,}+\\.[A-Za-z0-9_-]++(?:\\.[A-Za-z0-9_-]*+)?", MASK),
            new Redaction("\\?[^\\s\"'<>=?]{1,100}+=[^\\s\"'<>]*+", "?" + MASK),
            new Redaction("(://)[^/\\s:@]{1,200}+:[^/\\s@]{1,200}+@", "$1" + MASK + "@"),
            new Redaction("(?i)((?:password|passwd|secret|access_?token|refresh_?token|id_?token|code_?verifier"
                    + "|api_?key|signing-key|encryption-key)\"?\\s{0,3}[=:]\\s{0,3}\"?)[^\\s\"'&,;})\\]]++",
                    "$1" + MASK));

    private LogText() {
    }

    /**
     * Takes the ticket out of an upload path and keeps the path a valid URI, for the {@code instance} of a problem.
     */
    public static String maskUploadTicket(String path) {
        return UPLOAD_TICKET.matcher(path).replaceAll("$1redacted");
    }

    /**
     * Replaces control characters and line separators by a space, so that a value cannot start a line of its own.
     */
    public static String printable(String value) {
        StringBuilder clean = new StringBuilder(value.length());
        value.codePoints().forEach(point -> clean.appendCodePoint(isLineBreaking(point) ? ' ' : point));
        return clean.toString();
    }

    /**
     * Masks what looks like a credential: Ahem keys and tokens, bearer values, JSON Web Tokens, public media tokens, upload
     * tickets,
     * query strings and the values of parameters named like a secret. It is a safety net. Code that logs still leaves
     * secrets out in the first place.
     */
    public static String redact(String value) {
        String safe = value;
        for (Redaction redaction : REDACTIONS) {
            safe = redaction.pattern().matcher(safe).replaceAll(redaction.replacement());
        }
        return safe;
    }

    /**
     * For text that Ahem did not write, such as the reason a network gave. Keeps the sentence and leaves out what it
     * can carry along: a response body, the path of an address and long opaque values. Returns {@code null} for
     * {@code null}.
     */
    public static String freeText(String value) {
        if (value == null) {
            return null;
        }
        String safe = BODY.matcher(truncate(value, MAX_FREE_TEXT_INPUT)).replaceFirst("[body left out]");
        safe = URL.matcher(safe).replaceAll("$1/" + MASK);
        safe = OPAQUE.matcher(redact(safe)).replaceAll(MASK);
        return truncate(safe, MAX_FREE_TEXT);
    }

    /**
     * For the reason of a failure, which is kept and shown to the user: one line of at most 1000 characters (and the
     * mark that it was cut), without what looks like a credential and without long opaque values.
     */
    public static String storedReason(String value) {
        String safe = printable(truncate(value, MAX_FREE_TEXT_INPUT));
        return truncate(OPAQUE.matcher(redact(safe)).replaceAll(MASK), MAX_STORED_REASON);
    }

    public static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength) + "...";
    }

    private static boolean isLineBreaking(int point) {
        int type = Character.getType(point);
        return Character.isISOControl(point) || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR || type == Character.FORMAT
                || type == Character.SURROGATE;
    }

    private record Redaction(Pattern pattern, String replacement) {

        Redaction(String regex, String replacement) {
            this(Pattern.compile(regex), replacement);
        }
    }
}
