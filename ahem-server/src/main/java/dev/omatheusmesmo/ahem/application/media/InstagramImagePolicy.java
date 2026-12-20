package dev.omatheusmesmo.ahem.application.media;

import dev.omatheusmesmo.ahem.domain.DomainException;

public final class InstagramImagePolicy {

    public static final long MAX_FILE_SIZE_BYTES = 8L * 1024 * 1024;
    public static final long MAX_REEL_COVER_PIXELS = 9_000_000L;
    public static final int MIN_WIDTH = 320;
    public static final int MAX_WIDTH = 1440;
    public static final double MIN_ASPECT_RATIO = 0.8;
    public static final double MAX_ASPECT_RATIO = 1.91;

    private InstagramImagePolicy() {
    }

    public static void validateDimensions(Integer width, Integer height) {
        if (width == null || height == null || width <= 0 || height <= 0) {
            throw new DomainException("Instagram feed images must have readable dimensions");
        }
        if (width < MIN_WIDTH) {
            throw new DomainException("Instagram feed images must be at least 320 pixels wide");
        }
        double aspectRatio = (double) width / height;
        if (aspectRatio < MIN_ASPECT_RATIO || aspectRatio > MAX_ASPECT_RATIO) {
            throw new DomainException("Instagram feed image aspect ratio must be between 4:5 and 1.91:1");
        }
    }

    public static void validateJpeg(int width, int height, long sizeBytes) {
        validateDimensions(width, height);
        if (sizeBytes > MAX_FILE_SIZE_BYTES) {
            throw new DomainException("Instagram feed JPEG images must be no larger than 8 MiB");
        }
    }

    public static void validateReelCoverDimensions(Integer width, Integer height) {
        if (width == null || height == null || width <= 0 || height <= 0) {
            throw new DomainException("Instagram Reel covers must have readable dimensions");
        }
        if ((long) width * height > MAX_REEL_COVER_PIXELS) {
            throw new DomainException("Instagram Reel covers must not exceed 9 megapixels");
        }
    }

    public static void validateReelCoverJpeg(int width, int height, long sizeBytes) {
        validateReelCoverDimensions(width, height);
        if (sizeBytes > MAX_FILE_SIZE_BYTES) {
            throw new DomainException("Instagram Reel cover JPEG images must be no larger than 8 MiB");
        }
    }
}
