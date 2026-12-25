package dev.omatheusmesmo.ahem.kit;

public enum KitPublicationFormat {
    X_THREAD,
    LINKEDIN_DOCUMENT,
    LINKEDIN_VIDEO,
    LINKEDIN_POST,
    INSTAGRAM_CAROUSEL,
    INSTAGRAM_REEL,
    INSTAGRAM_IMAGE,
    YOUTUBE_SHORT,
    YOUTUBE_VIDEO;

    public boolean youTube() {
        return this == YOUTUBE_SHORT || this == YOUTUBE_VIDEO;
    }
}
