package dev.omatheusmesmo.ahem.api;

/**
 * Text limits of one publication format. {@code null} means the format sets no limit of its own.
 *
 * @param maxCharacters limit of each item's text
 * @param maxCharactersLongPosts limit for an X account with long posts (X Premium), null for other formats
 * @param urlWeight characters every URL counts as, whatever its length
 * @param maxAltTextCharacters {@code null} when the format does not accept alt text
 * @param forbiddenCharacters characters refused in the title and the text
 */
public record TextRulesResponse(
        Integer maxCharacters,
        Integer maxCharactersLongPosts,
        Integer urlWeight,
        boolean titleRequired,
        Integer maxTitleCharacters,
        Integer maxHashtags,
        Integer maxMentions,
        Integer maxAltTextCharacters,
        String forbiddenCharacters) {
}
