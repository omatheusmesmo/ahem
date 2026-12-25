package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.DeviceAuthorization;
import dev.omatheusmesmo.ahem.domain.DeviceAuthorizationStatus;
import dev.omatheusmesmo.ahem.domain.Role;

public interface DeviceAuthorizationRepository {

    DeviceAuthorization save(DeviceAuthorization authorization);

    /**
     * Counts the authorizations that have not expired. Until the current transaction ends, other callers of this
     * method wait, so a limit checked against the result cannot be overshot by concurrent requests.
     */
    long lockAndCountUnexpired(Instant now);

    long countUnexpiredForClient(String clientId, Instant now);

    void deleteExpiredBefore(Instant cutoff);

    Optional<DeviceAuthorization> findByDeviceCodeHash(String deviceCodeHash);

    Optional<DeviceAuthorization> findByUserCodeHash(String userCodeHash);

    void recordPoll(UUID id, Instant polledAt, int intervalSeconds);

    /**
     * Records the decision of a person on an authorization that is still pending.
     *
     * @param role the granted role, or {@code null} for a denial
     * @return false when it was no longer pending
     */
    boolean decide(UUID id, DeviceAuthorizationStatus decision, UUID ownerUserId, Role role);

    /**
     * @return false when it was not approved, or another request consumed it first
     */
    boolean consume(UUID id);

    void denyAll();

    int denyAllForOwner(UUID ownerUserId);
}
