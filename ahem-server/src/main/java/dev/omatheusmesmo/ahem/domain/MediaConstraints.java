package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.Set;

/**
 * Media limits for a {@link PublicationFormat}. Network adapters tighten these bounds as needed.
 *
 * @param maxItems media files of the whole publication; {@code null} when only each item has a limit
 */
public record MediaConstraints(
        long maxSizeBytes,
        Set<String> acceptedContentTypes,
        Double minAspectRatio,
        Double maxAspectRatio,
        Long minDurationMs,
        Long maxDurationMs,
        Integer maxItems,
        Integer maxCaptionCharacters,
        Integer maxHashtags,
        Integer maxWidth,
        Set<String> acceptedVideoCodecs,
        Set<String> acceptedAudioCodecs,
        Double minFrameRate,
        Double maxFrameRate,
        Integer maxAudioSampleRate,
        Set<Integer> acceptedAudioChannels) {

    public MediaConstraints {
        Objects.requireNonNull(acceptedContentTypes, "acceptedContentTypes");
        acceptedContentTypes = Set.copyOf(acceptedContentTypes);
        Objects.requireNonNull(acceptedVideoCodecs, "acceptedVideoCodecs");
        acceptedVideoCodecs = Set.copyOf(acceptedVideoCodecs);
        Objects.requireNonNull(acceptedAudioCodecs, "acceptedAudioCodecs");
        acceptedAudioCodecs = Set.copyOf(acceptedAudioCodecs);
        Objects.requireNonNull(acceptedAudioChannels, "acceptedAudioChannels");
        acceptedAudioChannels = Set.copyOf(acceptedAudioChannels);
    }

    public MediaConstraints(long maxSizeBytes, Set<String> acceptedContentTypes, Double minAspectRatio,
            Double maxAspectRatio, Long minDurationMs, Long maxDurationMs, Integer maxItems) {
        this(maxSizeBytes, acceptedContentTypes, minAspectRatio, maxAspectRatio, minDurationMs, maxDurationMs, maxItems,
                null, null, null, Set.of(), Set.of(), null, null, null, Set.of());
    }

    public MediaConstraints(long maxSizeBytes, Set<String> acceptedContentTypes, Double minAspectRatio,
            Double maxAspectRatio, Long minDurationMs, Long maxDurationMs, Integer maxItems,
            Integer maxCaptionCharacters, Integer maxHashtags) {
        this(maxSizeBytes, acceptedContentTypes, minAspectRatio, maxAspectRatio, minDurationMs, maxDurationMs, maxItems,
                maxCaptionCharacters, maxHashtags, null, Set.of(), Set.of(), null, null, null, Set.of());
    }

    public MediaConstraints(long maxSizeBytes, Set<String> acceptedContentTypes, Double minAspectRatio,
            Double maxAspectRatio, Long minDurationMs, Long maxDurationMs, Integer maxItems,
            Integer maxCaptionCharacters, Integer maxHashtags, Integer maxWidth) {
        this(maxSizeBytes, acceptedContentTypes, minAspectRatio, maxAspectRatio, minDurationMs, maxDurationMs, maxItems,
                maxCaptionCharacters, maxHashtags, maxWidth, Set.of(), Set.of(), null, null, null, Set.of());
    }

    public MediaConstraints(long maxSizeBytes, Set<String> acceptedContentTypes, Double minAspectRatio,
            Double maxAspectRatio, Long minDurationMs, Long maxDurationMs, Integer maxItems,
            Integer maxCaptionCharacters, Integer maxHashtags, Integer maxWidth, Set<String> acceptedVideoCodecs,
            Set<String> acceptedAudioCodecs, Double minFrameRate, Double maxFrameRate) {
        this(maxSizeBytes, acceptedContentTypes, minAspectRatio, maxAspectRatio, minDurationMs, maxDurationMs, maxItems,
                maxCaptionCharacters, maxHashtags, maxWidth, acceptedVideoCodecs, acceptedAudioCodecs, minFrameRate,
                maxFrameRate, null, Set.of());
    }

    public void validate(MediaAsset asset) {
        Objects.requireNonNull(asset, "asset");
        if (!acceptedContentTypes.isEmpty() && !acceptedContentTypes.contains(asset.contentType())) {
            throw new DomainException("Content type " + asset.contentType() + " is not accepted for this format");
        }
        if (maxSizeBytes > 0 && asset.sizeBytes() > maxSizeBytes) {
            throw new DomainException("Media size " + asset.sizeBytes() + " exceeds limit of " + maxSizeBytes + " bytes");
        }
        if (minAspectRatio != null || maxAspectRatio != null) {
            if (asset.width() == null || asset.height() == null || asset.height() <= 0) {
                throw new DomainException("Media dimensions could not be verified for this format");
            }
            double ratio = (double) asset.width() / asset.height();
            if (minAspectRatio != null && ratio < minAspectRatio) {
                throw new DomainException("Media aspect ratio " + ratio + " is below minimum " + minAspectRatio);
            }
            if (maxAspectRatio != null && ratio > maxAspectRatio) {
                throw new DomainException("Media aspect ratio " + ratio + " exceeds maximum " + maxAspectRatio);
            }
        }
        boolean video = asset.contentType().startsWith("video/");
        if (video && maxWidth != null) {
            if (asset.width() == null || asset.height() == null || asset.height() <= 0) {
                throw new DomainException("Video dimensions could not be verified for this format");
            }
            if (asset.width() > maxWidth) {
                throw new DomainException("Video width " + asset.width() + " exceeds maximum " + maxWidth);
            }
        }
        if (video && (minDurationMs != null || maxDurationMs != null) && asset.durationMs() == null) {
            throw new DomainException("Video duration could not be verified for this format");
        }
        if (asset.durationMs() != null) {
            if (minDurationMs != null && asset.durationMs() < minDurationMs) {
                throw new DomainException(
                        "Media duration " + asset.durationMs() + " ms is below minimum " + minDurationMs + " ms");
            }
            if (maxDurationMs != null && asset.durationMs() > maxDurationMs) {
                throw new DomainException(
                        "Media duration " + asset.durationMs() + " ms exceeds maximum " + maxDurationMs + " ms");
            }
        }
        if (video) {
            if (!acceptedVideoCodecs.isEmpty()
                    && (asset.videoCodec() == null || !acceptedVideoCodecs.contains(asset.videoCodec()))) {
                throw new DomainException("Video codec " + asset.videoCodec() + " is not accepted for this format");
            }
            if (!acceptedAudioCodecs.isEmpty()
                    && (asset.audioCodec() == null || !acceptedAudioCodecs.contains(asset.audioCodec()))) {
                throw new DomainException("Audio codec " + asset.audioCodec() + " is not accepted for this format");
            }
            if (maxAudioSampleRate != null && (asset.audioSampleRate() == null
                    || asset.audioSampleRate() <= 0 || asset.audioSampleRate() > maxAudioSampleRate)) {
                throw new DomainException("Audio sample rate is outside the accepted range");
            }
            if (!acceptedAudioChannels.isEmpty()
                    && (asset.audioChannels() == null || !acceptedAudioChannels.contains(asset.audioChannels()))) {
                throw new DomainException("Audio channel count is not accepted for this format");
            }
            if (minFrameRate != null || maxFrameRate != null) {
                Double frameRate = asset.frameRate();
                Double assetMinFrameRate = asset.minFrameRate();
                Double assetMaxFrameRate = asset.maxFrameRate();
                if (frameRate == null || !Double.isFinite(frameRate) || assetMinFrameRate == null
                        || !Double.isFinite(assetMinFrameRate) || assetMaxFrameRate == null
                        || !Double.isFinite(assetMaxFrameRate)
                        || minFrameRate != null && frameRate < minFrameRate
                        || minFrameRate != null && assetMinFrameRate < minFrameRate
                        || maxFrameRate != null && frameRate > maxFrameRate
                        || maxFrameRate != null && assetMaxFrameRate > maxFrameRate) {
                    throw new DomainException("Video frame rate is outside the accepted range");
                }
            }
        }
    }

    public void validateItemCount(int count) {
        if (count < 0) {
            throw new DomainException("Media item count cannot be negative");
        }
        if (maxItems != null && count > maxItems) {
            throw new DomainException("Media item count " + count + " exceeds maximum " + maxItems);
        }
    }

    public void validateCaption(String caption) {
        Objects.requireNonNull(caption, "caption");
        int characters = caption.codePointCount(0, caption.length());
        if (maxCaptionCharacters != null && characters > maxCaptionCharacters) {
            throw new DomainException("Caption exceeds " + maxCaptionCharacters + " characters");
        }
        int hashtags = hashtagCount(caption);
        if (maxHashtags != null && hashtags > maxHashtags) {
            throw new DomainException("Caption exceeds " + maxHashtags + " hashtags");
        }
    }

    public static int hashtagCount(String caption) {
        int count = 0;
        for (int index = 0; index < caption.length();) {
            int codePoint = caption.codePointAt(index);
            if (codePoint == '#') {
                int nextIndex = index + Character.charCount(codePoint);
                if (nextIndex < caption.length()) {
                    int next = caption.codePointAt(nextIndex);
                    int previous = index == 0 ? -1 : caption.codePointBefore(index);
                    if (isHashtagCharacter(next) && !isHashtagCharacter(previous)) {
                        count++;
                    }
                }
            }
            index += Character.charCount(codePoint);
        }
        return count;
    }

    private static boolean isHashtagCharacter(int codePoint) {
        return codePoint == '_' || Character.isLetterOrDigit(codePoint);
    }
}
