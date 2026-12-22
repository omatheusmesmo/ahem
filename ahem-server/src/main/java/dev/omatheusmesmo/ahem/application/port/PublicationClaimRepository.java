package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PublicationClaimRepository {

    /**
     * Atomically claims due publications using {@code FOR UPDATE SKIP LOCKED}, returning at most
     * one publication per account up to {@code limit}.
     */
    List<UUID> claimDuePublicationsAcrossOwners(Instant now, boolean includeScheduledWithoutApproval, String workerId,
            Instant leaseUntil, int limit);

    void renewLease(UUID publicationId, String workerId, Instant leaseUntil);

    void releaseLease(UUID publicationId);

    long countPublishedOnAccountAcrossOwners(UUID accountId, Instant since);
}
