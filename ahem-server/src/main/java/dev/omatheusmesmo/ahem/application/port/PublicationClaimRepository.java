package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PublicationClaimRepository {

    /**
     * Atomically claims due publications using {@code FOR UPDATE SKIP LOCKED}, returning at most
     * one publication per account of a network (whoever connected it) up to {@code limit}. Users take turns:
     * everyone with due work gets a slot before anyone gets a second one, the one served longest ago first.
     * Publications of disabled users wait.
     */
    List<UUID> claimDuePublicationsAcrossOwners(Instant now, boolean includeScheduledWithoutApproval, String workerId,
            Instant leaseUntil, int limit);

    void renewLease(UUID publicationId, String workerId, Instant leaseUntil);

    void releaseLease(UUID publicationId);

    /**
     * Releases the lease only while {@code workerId} still holds it, so that a lease another worker
     * claimed in the meantime stays in place.
     */
    void releaseLease(UUID publicationId, String workerId);

    /** What was published on the account of the network, counting every user who connected it. */
    long countPublishedOnAccountAcrossOwners(UUID accountId, Instant since);
}
