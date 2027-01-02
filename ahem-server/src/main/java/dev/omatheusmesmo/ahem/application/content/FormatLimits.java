package dev.omatheusmesmo.ahem.application.content;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * The text and media limits of each format, as {@link PublicationValidator} enforces them.
 * {@code null} means the format has no such limit.
 *
 * @param maxMediaPerItem media attachments of one item; {@link MediaConstraints#maxItems()} bounds the
 *        whole publication
 * @param forbiddenCharacters characters the network refuses in every text field it is sent, so a field
 *        cannot be left out
 */
public record FormatLimits(PublicationFormat format, TextUnit textUnit, int maxText, boolean titleRequired,
        Integer maxTitle, Integer maxHashtags, Integer maxMentions, Integer maxMediaPerItem, MediaConstraints media,
        String forbiddenCharacters) {

    private static final int LINKEDIN_MAX_TEXT = 3000;
    private static final int INSTAGRAM_MAX_MENTIONS = 20;
    private static final int YOUTUBE_MAX_TITLE = 100;
    private static final int YOUTUBE_MAX_DESCRIPTION = 5000;
    private static final String YOUTUBE_FORBIDDEN_CHARACTERS = "<>";

    private static final Map<PublicationFormat, FormatLimits> LIMITS = Stream.of(PublicationFormat.values())
            .collect(Collectors.toUnmodifiableMap(Function.identity(), FormatLimits::limitsOf));

    public static FormatLimits of(PublicationFormat format) {
        return LIMITS.get(format);
    }

    /** The limits for one account: only an X post depends on the account. */
    public static FormatLimits of(PublicationFormat format, boolean longPosts) {
        FormatLimits limits = of(format);
        if (format != PublicationFormat.X_THREAD || !longPosts) {
            return limits;
        }
        return new FormatLimits(format, limits.textUnit, XTextLength.LONG_POST_MAX_LENGTH, limits.titleRequired,
                limits.maxTitle, limits.maxHashtags, limits.maxMentions, limits.maxMediaPerItem, limits.media,
                limits.forbiddenCharacters);
    }

    /** Whether the value holds one of the {@link #forbiddenCharacters()}. */
    public boolean refuses(String value) {
        return forbiddenCharacters != null && value != null
                && forbiddenCharacters.chars().anyMatch(character -> value.indexOf(character) >= 0);
    }

    /** The forbidden characters as an error message names them. */
    public String forbiddenList() {
        return forbiddenCharacters.chars()
                .mapToObj(character -> "'" + Character.toString(character) + "'")
                .collect(Collectors.joining(" or "));
    }

    /** How many media files one item takes: its own limit, or the one of the whole publication. */
    public int mediaSlots() {
        return maxMediaPerItem != null ? maxMediaPerItem : media.maxItems();
    }

    private static FormatLimits limitsOf(PublicationFormat format) {
        MediaConstraints media = MediaConstraintPolicy.forFormat(format);
        return switch (format) {
            case X_THREAD -> new FormatLimits(format, TextUnit.X_WEIGHTED, XTextLength.MAX_LENGTH, false, null, null,
                    null, MediaConstraintPolicy.X_MAX_MEDIA_PER_POST, media, null);
            case LINKEDIN_DOCUMENT -> new FormatLimits(format, TextUnit.UTF16_UNITS, LINKEDIN_MAX_TEXT, true, null,
                    null, null, null, media, null);
            case LINKEDIN_POST -> new FormatLimits(format, TextUnit.UTF16_UNITS, LINKEDIN_MAX_TEXT, false, null, null,
                    null, null, media, null);
            case LINKEDIN_VIDEO -> new FormatLimits(format, TextUnit.CODE_POINTS, LINKEDIN_MAX_TEXT, false, null, null,
                    null, null, media, null);
            case INSTAGRAM_CAROUSEL, INSTAGRAM_REEL -> new FormatLimits(format, TextUnit.CODE_POINTS,
                    media.maxCaptionCharacters(), false, null, media.maxHashtags(), null, null, media, null);
            case INSTAGRAM_IMAGE -> new FormatLimits(format, TextUnit.CODE_POINTS, media.maxCaptionCharacters(), false,
                    null, media.maxHashtags(), INSTAGRAM_MAX_MENTIONS, null, media, null);
            case YOUTUBE_SHORT, YOUTUBE_VIDEO -> new FormatLimits(format, TextUnit.CODE_POINTS,
                    YOUTUBE_MAX_DESCRIPTION, true, YOUTUBE_MAX_TITLE, null, null, null, media,
                    YOUTUBE_FORBIDDEN_CHARACTERS);
        };
    }
}
