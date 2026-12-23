package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;

public interface PasskeyRepository {

    int MAX_PER_USER = 20;

    /**
     * Records an issued challenge. A known one is accepted again, with the later expiry, only for the same user
     * and type while unused.
     */
    boolean recordChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant expiresAt);

    /** Uses up a recorded challenge: true at most once, and only for its user and type before it expires. */
    boolean consumeChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant now);

    /** Returns false when the credential id is already registered, to this user or to another. */
    boolean save(PasskeyCredential credential, Instant now);

    /** For verification only: the caller checks the owner of what it gets. */
    Optional<PasskeyCredential> findByCredentialIdAcrossOwners(String credentialId);

    /** Oldest first, at most {@link #MAX_PER_USER}. */
    List<PasskeyCredential> findByUserId(UUID userId);

    /**
     * Moves the counter of a credential of the user forward. False when there is no such credential or the counter
     * is not greater than the stored one, unless both are zero.
     */
    boolean advanceCounter(UUID userId, String credentialId, long counter);
}
