package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/** A {@link CompositionFindingResponse} of one kit post. */
public record KitCompositionFindingResponse(
        String postKitFolder,
        String severity,
        UUID accountId,
        String field,
        Long limit,
        Long found,
        Long excess,
        String message) {

    public CompositionFindingResponse finding() {
        return new CompositionFindingResponse(severity, accountId, field, limit, found, excess, message);
    }
}
