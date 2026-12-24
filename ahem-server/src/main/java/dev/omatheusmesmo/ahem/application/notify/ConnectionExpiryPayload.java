package dev.omatheusmesmo.ahem.application.notify;

import java.time.Instant;
import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

@JqMapped
@RegisterForReflection
public record ConnectionExpiryPayload(
        String event,
        String text,
        String accountId,
        String network,
        String handle,
        Instant expiresAt,
        Instant occurredAt,
        List<ChatAttachment> attachments) {
}
