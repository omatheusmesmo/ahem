package dev.omatheusmesmo.ahem.domain;

import java.util.UUID;

public class MediaPurgedException extends DomainException {

    public MediaPurgedException(UUID mediaAssetId) {
        super("The file of media asset " + mediaAssetId + " was removed after publishing. Upload the same file again"
                + " to use it.");
    }
}
