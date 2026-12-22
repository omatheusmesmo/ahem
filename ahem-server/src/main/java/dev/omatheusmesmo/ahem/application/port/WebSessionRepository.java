package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.WebSession;

public interface WebSessionRepository {

    void create(WebSession session);

    Optional<WebSession> findById(UUID id);

    Optional<WebSession> findByTokenHash(String tokenHash);

    /**
     * Sessions that can still sign a request in: not revoked, not expired and of the current session version of
     * their user. Most recently seen first.
     */
    List<Listed> findActive(Instant now, PageRequest page);

    List<Listed> findActiveOfUser(UUID userId, Instant now, PageRequest page);

    /**
     * Records that the session was seen, unless it already was after {@code notAfter}. The condition is part of
     * the update, so concurrent requests write once.
     */
    void touch(UUID id, Instant now, String address, Instant expiresAt, Instant notAfter);

    /**
     * Drops the second factor verification of a session made from another address. Returns false when there was
     * none to drop.
     */
    boolean voidStepUp(UUID id, String address);

    void recordStepUp(UUID id, Instant at, String address);

    void changeSessionVersion(UUID id, int sessionVersion);

    /** Returns false when the session is unknown or already revoked. */
    boolean revoke(UUID id, Instant at);

    record Listed(WebSession session, String username) {
    }
}
