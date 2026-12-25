package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An append-only security audit record. Never contains secrets, passwords, tokens or post text.
 */
public record AuditEvent(
        UUID id,
        Instant at,
        String actor,
        String actorType,
        String action,
        String target,
        String outcome,
        String clientAddress,
        UUID actorUserId,
        AuditedAccount account) {

    /** Actor type of an event whose actor is a name somebody typed and no account has. */
    public static final String UNVERIFIED = "unverified";

    /** An event without a connected account to describe, such as every stored one. */
    public AuditEvent(UUID id, Instant at, String actor, String actorType, String action, String target,
            String outcome, String clientAddress, UUID actorUserId) {
        this(id, at, actor, actorType, action, target, outcome, clientAddress, actorUserId, null);
    }

    /** An event no user id is known for. */
    public AuditEvent(UUID id, Instant at, String actor, String actorType, String action, String target,
            String outcome, String clientAddress) {
        this(id, at, actor, actorType, action, target, outcome, clientAddress, null);
    }

    public AuditEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(actorType, "actorType");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(outcome, "outcome");
    }

    /**
     * Whether the actor is a name its owner chose (an API key or an OAuth client), which can copy the name of
     * somebody else's. Showing it needs the name of the user next to it.
     */
    public boolean actsThroughNamedCredential() {
        return "api-key".equals(actorType) || "oauth".equals(actorType);
    }

    /**
     * The actor to copy outside the database. A name that matched no account is not copied, because it can be a
     * password typed into the user name field.
     */
    public String exportedActor() {
        return UNVERIFIED.equals(actorType) ? UNVERIFIED : actor;
    }
}
