package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.AuditEvent;

public interface AuditEventRepository {

    AuditEvent save(AuditEvent event);

    List<AuditEvent> findAll(PageRequest page);

    /** The action of the newest event that has one of these actions. */
    Optional<String> latestAction(Set<String> actions);

    /**
     * Whether {@code actor} has a successful sign-in from {@code clientAddress} between the two instants, ignoring
     * the event with id {@code excluded}.
     */
    boolean hasSuccessfulSignIn(String actor, String clientAddress, Instant since, Instant until, UUID excluded);

    /**
     * Whether the user signed in or passed a step-up from {@code clientAddress} between the two instants, ignoring
     * the event with id {@code excluded}.
     */
    boolean hasSuccessfulAuthentication(UUID userId, String clientAddress, Instant since, Instant until,
            UUID excluded);
}
