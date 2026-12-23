package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What deleting a user needs from the database. Every statement is limited to that user. */
public interface UserPurgeRepository {

    int cancelQueuedPublications(UUID userId, Instant now);

    void dropPendingAuthorizations(UUID userId);

    Optional<Instant> deletionRequestedAt(UUID userId);

    /**
     * Moves the YouTube quota already spent to another user's account of the same channel, so that the day's count
     * of the channel does not go down.
     */
    void handOverQuotaUsage(UUID userId);

    /** The recorded cost stays in the instance totals, without pointing at anything of the user. */
    void detachRecordedSpend(UUID userId);

    boolean hasPublicationInFlight(UUID userId, Instant now);

    List<UUID> usersBeingDeleted(int limit);

    /** Media of the user stored outside their directory that no other user points at. */
    List<String> unsharedMediaOutsideOwnDirectory(UUID userId);

    /**
     * Removes every row of a user being deleted and then the user, in one transaction. Audit events stay.
     *
     * @return {@code false} when there is no such user being deleted
     */
    boolean purge(UUID userId);
}
