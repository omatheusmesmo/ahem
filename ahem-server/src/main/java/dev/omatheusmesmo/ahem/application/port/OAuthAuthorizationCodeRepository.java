package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.OAuthAuthorizationCode;

public interface OAuthAuthorizationCodeRepository {

    OAuthAuthorizationCode save(OAuthAuthorizationCode code);

    Optional<OAuthAuthorizationCode> findByCodeHash(String codeHash);

    boolean markConsumed(UUID id, Instant consumedAt);

    void consumeAll(Instant consumedAt);

    /**
     * Consumes the pending codes of the user, so that they cannot be exchanged.
     *
     * @return how many codes were consumed
     */
    int consumeAllForOwner(UUID ownerUserId, Instant consumedAt);
}
