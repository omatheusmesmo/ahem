package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Instant;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.media.PublicMediaAddress;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;

/**
 * The failure of a container, with a hint about the public media path when Ahem saw no request for any file
 * of the publication since the container was created.
 */
@ApplicationScoped
class InstagramFetchHint {

    private final PublicMediaLinks links;
    private final PublicMediaAddress address;

    InstagramFetchHint(PublicMediaLinks links, PublicMediaAddress address) {
        this.links = links;
        this.address = address;
    }

    StepResult.Fatal failure(String reason, String networkStatus, UUID publicationId, Instant containerCreatedAt) {
        if (!links.neverRequested(publicationId, containerCreatedAt)) {
            return InstagramFailedContainer.failure(reason, networkStatus);
        }
        String sentence = reason.endsWith(".") ? reason : reason + ".";
        return InstagramFailedContainer.failure(sentence + " Instagram never requested the file from Ahem. Check that "
                + address.baseUrl() + "/public/media/ is reachable from the internet with no country block, "
                + "bot challenge or login in front of it.", networkStatus);
    }
}
