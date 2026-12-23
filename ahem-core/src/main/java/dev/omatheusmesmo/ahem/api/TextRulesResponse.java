package dev.omatheusmesmo.ahem.api;

/**
 * Text limits of one publication format. {@code null} means the format sets no limit of its own.
 *
 * @param maxCharacters limit of each item's text
 * @param urlWeight characters every URL counts as, whatever its length
 * @param maxAltTextCharacters {@code null} when the format does not accept alt text
 */
public record TextRulesResponse(
        Integer maxCharacters,
        Integer urlWeight,
        boolean titleRequired,
        Integer maxTitleCharacters,
        Integer maxHashtags,
        Integer maxMentions,
        Integer maxAltTextCharacters) {
}
