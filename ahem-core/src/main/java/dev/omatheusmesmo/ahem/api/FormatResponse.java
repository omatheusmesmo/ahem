package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * The limits of one publication format, as the server enforces them. A missing number means the format
 * has no such limit.
 *
 * @param textUnit {@code X_WEIGHTED}, {@code UTF16_UNITS} or {@code CODE_POINTS}
 * @param maxText limit of an account without long posts, or of the account that was asked about
 * @param maxTextLongPosts limit of an X account with long posts (X Premium); null for other formats and when
 *        one account was asked about
 * @param maxMedia media files of the whole publication; null for an X thread, where only each post has a limit
 * @param maxMediaPerItem media files of one item
 */
public record FormatResponse(
        String format,
        String network,
        String textUnit,
        int maxText,
        Integer maxTextLongPosts,
        Integer urlWeight,
        boolean titleRequired,
        Integer maxTitle,
        Integer maxHashtags,
        Integer maxMentions,
        int maxItems,
        Integer maxMedia,
        Integer maxMediaPerItem,
        List<String> contentTypes,
        long maxMediaSizeBytes,
        Double minAspectRatio,
        Double maxAspectRatio,
        Long minDurationMs,
        Long maxDurationMs) {
}
