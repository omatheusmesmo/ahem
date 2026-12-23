package dev.omatheusmesmo.ahem.api;

/**
 * Content limits of one publication format.
 *
 * @param singleItem whether a publication of this format has exactly one item
 */
public record FormatRulesResponse(
        String format,
        boolean singleItem,
        TextRulesResponse text,
        MediaRulesResponse media) {
}
