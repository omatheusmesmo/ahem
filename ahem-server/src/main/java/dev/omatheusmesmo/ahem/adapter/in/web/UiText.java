package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

import io.quarkus.qute.TemplateExtension;

/**
 * Wording of enum constants and instants in the web UI. The API, the CLI and the MCP server keep the constant names.
 */
@TemplateExtension
final class UiText {

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter SECOND = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private static final Pattern FIRST_WORD = Pattern.compile("^x\\b");

    private UiText() {
    }

    /** {@code NEEDS_ATTENTION} reads "Needs attention" and {@code LINKEDIN_DOCUMENT} "LinkedIn document". */
    static String human(Object constant) {
        String words = words(constant);
        return words.isEmpty() ? words : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    /** The same words inside a sentence: {@code publish_now} reads "publish now". */
    static String words(Object constant) {
        String lower = String.valueOf(constant).replace('_', ' ').toLowerCase(Locale.ROOT)
                .replace("linkedin", "LinkedIn")
                .replace("youtube", "YouTube")
                .replace("instagram", "Instagram");
        return FIRST_WORD.matcher(lower).replaceFirst("X");
    }

    static String minute(Instant instant) {
        return MINUTE.format(instant);
    }

    static String second(Instant instant) {
        return SECOND.format(instant);
    }
}
