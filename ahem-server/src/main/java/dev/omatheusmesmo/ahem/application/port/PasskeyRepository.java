package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;

public interface PasskeyRepository {

    int MAX_PER_USER = 10;

    /**
     * Records an issued challenge. A known one is accepted again, with the later expiry, only for the same user
     * and type while unused.
     */
    boolean recordChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant expiresAt);

    /** Uses up a recorded challenge: true at most once, and only for its user and type before it expires. */
    boolean consumeChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant now);

    /** Returns false when the credential id is already registered, to this user or to another. */
    boolean save(Passkey passkey);

    /** For verification only: the caller checks the owner of what it gets. */
    Optional<Passkey> findByCredentialIdAcrossOwners(String credentialId);

    /** Oldest first, at most {@link #MAX_PER_USER}. */
    List<Passkey> findByUserId(UUID userId);

    /** Returns false, with nothing removed, when the user has no passkey of this id. */
    boolean delete(UUID userId, UUID passkeyId);

    /**
     * Records an accepted assertion: moves the counter of a credential of the user forward and sets when it was last
     * used. False, with nothing changed, when there is no such credential or the counter is not greater than the
     * stored one, unless both are zero.
     */
    boolean recordUse(UUID userId, String credentialId, long counter, Instant usedAt);
}
