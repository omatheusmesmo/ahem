package dev.omatheusmesmo.ahem.application.notify;

import java.time.Instant;
import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Body of a security alert. {@code text} is built from the {@link AlertNotice} wording (or the alert name), the
 * client address and, for an account of an instance administrator, the name of its network only, because chat services
 * render it as markup. The handle of that account is in the card alone. {@code attachments} is the card of the same event,
 * where every other value is a code span in a field. {@code actorUser} is the user who owns the API key or OAuth grant that
 * acted, and
 * {@code null} for any other actor. {@code publicationId} and {@code title}, the title of its post, are {@code null}
 * unless the event is about one publication. {@code title} is also {@code null} for a publication of a user who is
 * not an instance administrator, and {@code target} is {@code null} when such a user imports a kit. No post text is
 * ever included.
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
        String publicationId,
        String title,
        String outcome,
        String clientAddress,
        Instant occurredAt,
        long droppedAlerts,
        List<ChatAttachment> attachments) {
}
