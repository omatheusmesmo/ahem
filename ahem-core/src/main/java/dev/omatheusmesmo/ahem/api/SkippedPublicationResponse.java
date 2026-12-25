package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

public record SkippedPublicationResponse(UUID id, String network, String status, Instant scheduledAt) {
}
