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
        String clientAddress) {

    /** Actor type of an event whose actor is a name somebody typed and no account has. */
    public static final String UNVERIFIED = "unverified";

    public AuditEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(actorType, "actorType");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(outcome, "outcome");
    }

    /**
     * The actor to copy outside the database. A name that matched no account is not copied, because it can be a
     * password typed into the user name field.
     */
    public String exportedActor() {
        return UNVERIFIED.equals(actorType) ? UNVERIFIED : actor;
    }
}
