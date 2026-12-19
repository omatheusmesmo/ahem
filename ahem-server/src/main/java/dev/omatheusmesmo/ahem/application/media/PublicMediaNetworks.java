package dev.omatheusmesmo.ahem.application.media;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Networks that download media from a URL Ahem hosts, instead of accepting an upload.
 */
public final class PublicMediaNetworks {

    private PublicMediaNetworks() {
    }

    public static boolean requiresGateway(Network network) {
        return network == Network.INSTAGRAM;
    }
}
