package dev.omatheusmesmo.ahem.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Default {@link MediaConstraints} per {@link PublicationFormat}. Network adapter issues refine
 * platform-specific bounds.
 */
public final class MediaConstraintPolicy {

    /** X limits the media of each post, so a thread as a whole has no limit of its own. */
    public static final int X_MAX_MEDIA_PER_POST = 20;

    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;
    private static final Map<PublicationFormat, MediaConstraints> DEFAULTS = buildDefaults();

    private MediaConstraintPolicy() {
    }

    public static MediaConstraints forFormat(PublicationFormat format) {
        Objects.requireNonNull(format, "format");
        return DEFAULTS.get(format);
    }

    private static Map<PublicationFormat, MediaConstraints> buildDefaults() {
        Map<PublicationFormat, MediaConstraints> map = new EnumMap<>(PublicationFormat.class);
        map.put(PublicationFormat.X_THREAD, new MediaConstraints(
                512 * MB, Set.of("image/png", "image/jpeg", "video/mp4"), null, null, 0L, 1_200_000L, null));
        map.put(PublicationFormat.LINKEDIN_DOCUMENT, new MediaConstraints(
                100 * MB, Set.of("application/pdf"), null, null, null, null, 1));
        map.put(PublicationFormat.LINKEDIN_VIDEO, new MediaConstraints(
                512 * MB, Set.of("video/mp4", "image/png", "image/jpeg"), null, null, 3_000L, 600_000L, 2));
        map.put(PublicationFormat.LINKEDIN_POST, new MediaConstraints(
                5_000_000L, Set.of("image/png", "image/jpeg"), null, null, null, null, 20));
        map.put(PublicationFormat.INSTAGRAM_CAROUSEL, new MediaConstraints(
                30 * MB, Set.of("image/png", "image/jpeg"), 0.8, 1.91, null, null, 10, 2200, 30));
        map.put(PublicationFormat.INSTAGRAM_REEL, new MediaConstraints(
                300 * MB, Set.of("video/mp4", "video/quicktime", "image/png", "image/jpeg"), null, null,
                3_000L, 900_000L, 2, 2200, 30, 1920, Set.of("H264", "HEVC"), Set.of("AAC"), 23.0, 60.0,
                48_000, Set.of(1, 2)));
        map.put(PublicationFormat.INSTAGRAM_IMAGE, new MediaConstraints(
                30 * MB, Set.of("image/png", "image/jpeg"), 0.8, 1.91, null, null, 1, 2200, 30));
        map.put(PublicationFormat.YOUTUBE_SHORT, new MediaConstraints(
                2 * GB, Set.of("video/mp4", "image/png", "image/jpeg"), null, 1.0, 1_000L, 180_000L, 2));
        map.put(PublicationFormat.YOUTUBE_VIDEO, new MediaConstraints(
                2 * GB, Set.of("video/mp4", "image/png", "image/jpeg"), null, null, null, null, 2));
        return Map.copyOf(map);
    }
}
