package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.Set;

/**
 * Media limits for a {@link PublicationFormat}. Network adapters tighten these bounds as needed.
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
        Integer maxHashtags) {

    public MediaConstraints {
        Objects.requireNonNull(acceptedContentTypes, "acceptedContentTypes");
        acceptedContentTypes = Set.copyOf(acceptedContentTypes);
    }

    public MediaConstraints(long maxSizeBytes, Set<String> acceptedContentTypes, Double minAspectRatio,
            Double maxAspectRatio, Long minDurationMs, Long maxDurationMs, Integer maxItems) {
        this(maxSizeBytes, acceptedContentTypes, minAspectRatio, maxAspectRatio, minDurationMs, maxDurationMs, maxItems,
                null, null);
    }

    public void validate(MediaAsset asset) {
        Objects.requireNonNull(asset, "asset");
        if (!acceptedContentTypes.isEmpty() && !acceptedContentTypes.contains(asset.contentType())) {
            throw new DomainException("Content type " + asset.contentType() + " is not accepted for this format");
        }
        if (maxSizeBytes > 0 && asset.sizeBytes() > maxSizeBytes) {
            throw new DomainException("Media size " + asset.sizeBytes() + " exceeds limit of " + maxSizeBytes + " bytes");
        }
        if (asset.width() != null && asset.height() != null && asset.height() > 0) {
            double ratio = (double) asset.width() / asset.height();
            if (minAspectRatio != null && ratio < minAspectRatio) {
                throw new DomainException("Media aspect ratio " + ratio + " is below minimum " + minAspectRatio);
            }
            if (maxAspectRatio != null && ratio > maxAspectRatio) {
                throw new DomainException("Media aspect ratio " + ratio + " exceeds maximum " + maxAspectRatio);
            }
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

    private static int hashtagCount(String caption) {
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
