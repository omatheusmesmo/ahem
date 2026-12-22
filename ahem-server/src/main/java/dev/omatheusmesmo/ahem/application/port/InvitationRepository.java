package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.Invitation;

public interface InvitationRepository {

    void save(Invitation invitation);

    Optional<Invitation> findById(UUID id);

    Optional<Invitation> findByTokenHash(String tokenHash);

    /** Invitations ordered from the newest to the oldest. */
    List<Invitation> findPage(PageRequest page);

    /**
     * Marks a still usable invitation as accepted, in one conditional update, so that of two concurrent
     * acceptances exactly one wins.
     *
     * @return whether this call won
     */
    boolean claim(UUID id, UUID acceptedUserId, Instant now);

    /**
     * @return whether a pending invitation was revoked
     */
    boolean revoke(UUID id, Instant now);

    void revokePendingFor(String email, Instant now);

    void revokeAllPending(Instant now);

    /**
     * @return how many pending invitations created by the user were revoked
     */
    int revokePendingCreatedBy(UUID createdBy, Instant now);
}
