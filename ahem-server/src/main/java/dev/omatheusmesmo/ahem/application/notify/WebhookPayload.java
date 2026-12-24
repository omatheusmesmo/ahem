package dev.omatheusmesmo.ahem.application.notify;

import java.time.Instant;
import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

@JqMapped
@RegisterForReflection
public record WebhookPayload(
        String event,
        String text,
        String publicationId,
        String status,
        String previousStatus,
        String network,
        String permalink,
        String reason,
        Instant occurredAt,
        List<ChatAttachment> attachments) {
}
