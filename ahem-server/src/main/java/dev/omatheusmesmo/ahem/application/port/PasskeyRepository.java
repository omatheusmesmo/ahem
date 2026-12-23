package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;

public interface PasskeyRepository {

    /**
     * Records an issued challenge. A known one is accepted again, with the later expiry, only for the same user
     * and type while unused.
     */
    boolean recordChallenge(String challenge, String userName, PasskeyCeremonyType type, Instant expiresAt);

    /** Uses up a recorded challenge: true at most once, and only for its user and type before it expires. */
    boolean consumeChallenge(String challenge, String userName, PasskeyCeremonyType type, Instant now);

    /** Returns false when the credential id is already registered. */
    boolean save(PasskeyCredential credential);

    Optional<PasskeyCredential> findByCredentialId(String credentialId);

    List<PasskeyCredential> findByUserName(String userName);

    /** Moves the counter forward. False when it is not greater than the stored one, unless both are zero. */
    boolean advanceCounter(String credentialId, long counter);
}
