package dev.omatheusmesmo.ahem.domain;

public enum PublicationFormat {
    X_THREAD(Network.X),
    LINKEDIN_DOCUMENT(Network.LINKEDIN),
    LINKEDIN_VIDEO(Network.LINKEDIN),
    LINKEDIN_POST(Network.LINKEDIN),
    INSTAGRAM_CAROUSEL(Network.INSTAGRAM),
    INSTAGRAM_REEL(Network.INSTAGRAM),
    INSTAGRAM_IMAGE(Network.INSTAGRAM),
    YOUTUBE_SHORT(Network.YOUTUBE),
    YOUTUBE_VIDEO(Network.YOUTUBE);

    private final Network network;

    PublicationFormat(Network network) {
        this.network = network;
    }

    public Network network() {
        return network;
    }
}
