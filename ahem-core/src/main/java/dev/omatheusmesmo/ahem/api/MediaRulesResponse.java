package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Media limits of one publication format. {@code null} or an empty list means no limit.
 *
 * @param maxAttachments attachments of a whole publication, thumbnails included; null for an X thread, where
 *        only each post has a limit
 * @param maxAttachmentsPerItem attachments of a single item
 * @param maxSizeBytes size of one attachment
 * @param maxJpegSizeBytes tighter size limit of a JPEG attachment
 * @param maxThumbnailBytes tighter size limit of a thumbnail or cover
 * @param maxImagePixels width times height of one image attachment
 */
public record MediaRulesResponse(
        Integer maxAttachments,
        Integer maxAttachmentsPerItem,
        long maxSizeBytes,
        Long maxJpegSizeBytes,
        List<String> contentTypes,
        Double minAspectRatio,
        Double maxAspectRatio,
        Integer minImageWidth,
        Integer maxVideoWidth,
        Long minDurationMs,
        Long maxDurationMs,
        List<String> videoCodecs,
        List<String> audioCodecs,
        Double minFrameRate,
        Double maxFrameRate,
        Integer maxAudioSampleRate,
        List<Integer> audioChannels,
        Long maxThumbnailBytes,
        Long maxThumbnailPixels,
        Long maxImagePixels) {
}
