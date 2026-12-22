package dev.omatheusmesmo.ahem.kit;

import java.util.Locale;
import java.util.Optional;

enum KitFolderKind {
    LINKEDIN_CAROUSEL("linkedin-carousel", KitPublicationFormat.LINKEDIN_DOCUMENT),
    LINKEDIN_VIDEO("linkedin-video", KitPublicationFormat.LINKEDIN_VIDEO),
    LINKEDIN_POST("linkedin-post", KitPublicationFormat.LINKEDIN_POST),
    INSTAGRAM_CAROUSEL("instagram-carousel", KitPublicationFormat.INSTAGRAM_CAROUSEL),
    INSTAGRAM_REEL("instagram-reel", KitPublicationFormat.INSTAGRAM_REEL),
    INSTAGRAM_IMAGE("instagram-image", KitPublicationFormat.INSTAGRAM_IMAGE),
    X_THREAD("x-thread", KitPublicationFormat.X_THREAD),
    X_POST("x-post", KitPublicationFormat.X_THREAD),
    YOUTUBE_SHORT("youtube-short", KitPublicationFormat.YOUTUBE_SHORT),
    YOUTUBE("youtube", KitPublicationFormat.YOUTUBE_VIDEO);

    private final String suffix;
    private final KitPublicationFormat format;

    KitFolderKind(String suffix, KitPublicationFormat format) {
        this.suffix = suffix;
        this.format = format;
    }

    KitPublicationFormat format() {
        return format;
    }

    static Optional<KitFolderKind> fromSuffix(String suffix) {
        String normalized = suffix.toLowerCase(Locale.ROOT);
        for (KitFolderKind kind : values()) {
            if (kind.suffix.equals(normalized)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }
}
