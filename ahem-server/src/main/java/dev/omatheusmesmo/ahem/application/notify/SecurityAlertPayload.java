package dev.omatheusmesmo.ahem.application.notify;

import java.time.Instant;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Body of a security alert. {@code text} is built from the alert name and the client address only, because chat
 * services render it as markup. {@code actorUser} is the user who owns the API key or OAuth grant that acted, and
 * {@code null} for any other actor.
 */
@JqMapped
@RegisterForReflection
public record SecurityAlertPayload(
        String event,
        String alert,
        String text,
        String eventId,
        String action,
        String actor,
        String actorType,
        String actorUser,
        String target,
        String outcome,
        String clientAddress,
        Instant occurredAt,
        long droppedAlerts) {
}
