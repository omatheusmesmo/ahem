package dev.omatheusmesmo.ahem.application.security.oauth;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.DeviceAuthorizationRepository;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DeviceAuthorization;
import dev.omatheusmesmo.ahem.domain.DeviceAuthorizationStatus;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import dev.omatheusmesmo.ahem.domain.Role;

/**
 * The device authorization grant of RFC 8628: a client without a browser shows a short code, a signed-in person
 * approves it on any device, and the client polls the token endpoint until then.
 */
@ApplicationScoped
public class DeviceAuthorizationService {

    public static final String VERIFICATION_PATH = "/ui/device";

    private static final int SLOW_DOWN_SECONDS = 5;
    private static final int MAX_SCOPE_LENGTH = 256;
    private static final int MAX_RESOURCE_LENGTH = 2048;

    private final DeviceAuthorizationRepository authorizations;
    private final OAuthGrantIssuer issuer;
    private final OAuthServerConfig config;
    private final Clock clock;
    private final SecureRandom random;

    public DeviceAuthorizationService(DeviceAuthorizationRepository authorizations, OAuthGrantIssuer issuer,
            OAuthServerConfig config, Clock clock) {
        this.authorizations = authorizations;
        this.issuer = issuer;
        this.config = config;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    @AcrossOwners
    @Transactional
    public IssuedDeviceCode request(String clientId, String scope, String resource) {
        OAuthClient client = issuer.requireClient(clientId);
        Instant now = clock.instant();
        Duration lifetime = config.deviceCodeTtl();
        authorizations.deleteExpiredBefore(now.minus(lifetime));
        if (authorizations.lockAndCountUnexpired(now) >= config.maxDeviceAuthorizations()
                || authorizations.countUnexpiredForClient(client.id(), now) >= config
                        .maxDeviceAuthorizationsPerClient()) {
            throw new OAuthProtocolException(503, "temporarily_unavailable",
                    "Too many device sign-ins are waiting. They expire after " + lifetime.toMinutes()
                            + " minutes: try again later.");
        }
        String deviceCode = OAuthTokenSecret.generateDeviceCode(random);
        String userCode = UserCode.generate(random);
        int interval = Math.toIntExact(config.devicePollInterval().toSeconds());
        authorizations.save(new DeviceAuthorization(UUID.randomUUID(), OAuthTokenSecret.hash(deviceCode),
                OAuthTokenSecret.hash(userCode), client.id(), truncate(scope, MAX_SCOPE_LENGTH),
                truncate(resource, MAX_RESOURCE_LENGTH), DeviceAuthorizationStatus.PENDING, null, null, now,
                now.plus(lifetime), interval, null));
        return new IssuedDeviceCode(deviceCode, UserCode.format(userCode), issuer.baseUrl() + VERIFICATION_PATH,
                lifetime.toSeconds(), interval);
    }

    /** The authorization a person named by its code, while it waits for a decision. */
    @AcrossOwners
    @Transactional
    public Optional<PendingDevice> findPending(String enteredCode) {
        Instant now = clock.instant();
        Optional<String> code = UserCode.normalize(enteredCode);
        return code.flatMap(value -> authorizations.findByUserCodeHash(OAuthTokenSecret.hash(value)))
                .filter(authorization -> authorization.isAwaitingDecision(now))
                .map(authorization -> {
                    OAuthClient client = issuer.requireClient(authorization.clientId());
                    return new PendingDevice(authorization.id(), client.id(), client.clientName(),
                            authorization.scope(), UserCode.format(code.orElseThrow()));
                });
    }

    /**
     * @return false when the authorization was no longer waiting for a decision
     */
    @AcrossOwners
    @Transactional
    public boolean approve(UUID id, UUID ownerUserId, Role role) {
        issuer.refuseWhileLockedDown();
        issuer.requireMayGrant(ownerUserId, role);
        return authorizations.decide(id, DeviceAuthorizationStatus.APPROVED, ownerUserId, role);
    }

    /**
     * @return false when the authorization was no longer waiting for a decision
     */
    @AcrossOwners
    @Transactional
    public boolean deny(UUID id, UUID ownerUserId) {
        return authorizations.decide(id, DeviceAuthorizationStatus.DENIED, ownerUserId, null);
    }

    /**
     * One poll of the token endpoint. The record of the poll is kept when the answer is an OAuth error, so those do
     * not roll the transaction back.
     */
    @AcrossOwners
    @Transactional(dontRollbackOn = OAuthProtocolException.class)
    public IssuedTokens redeem(String deviceCode, String clientId) {
        issuer.refuseWhileLockedDown();
        if (clientId == null || clientId.isBlank()) {
            throw new OAuthProtocolException(400, "invalid_request", "client_id is required");
        }
        if (!OAuthTokenSecret.isDeviceCodeFormat(deviceCode)) {
            throw invalidDeviceCode();
        }
        DeviceAuthorization stored = authorizations.findByDeviceCodeHash(OAuthTokenSecret.hash(deviceCode))
                .filter(authorization -> authorization.clientId().equals(clientId))
                .filter(authorization -> authorization.status() != DeviceAuthorizationStatus.CONSUMED)
                .orElseThrow(DeviceAuthorizationService::invalidDeviceCode);
        Instant now = clock.instant();
        if (stored.isExpired(now)) {
            throw new OAuthProtocolException(400, "expired_token", "The device code has expired");
        }
        if (stored.status() == DeviceAuthorizationStatus.DENIED) {
            throw new OAuthProtocolException(400, "access_denied", "The authorization was denied");
        }
        recordPoll(stored, now);
        if (stored.status() == DeviceAuthorizationStatus.PENDING) {
            throw new OAuthProtocolException(400, "authorization_pending", "The authorization is still pending");
        }
        AppUser owner = issuer.activeOwner(stored.ownerUserId());
        if (!authorizations.consume(stored.id())) {
            throw invalidDeviceCode();
        }
        return issuer.openGrant(issuer.requireClient(clientId), owner, stored.role(), stored.resource(), now);
    }

    private void recordPoll(DeviceAuthorization stored, Instant now) {
        boolean tooSoon = stored.isPolledTooSoon(now);
        int interval = stored.intervalSeconds() + (tooSoon ? SLOW_DOWN_SECONDS : 0);
        authorizations.recordPoll(stored.id(), now, interval);
        if (tooSoon) {
            throw new OAuthProtocolException(400, "slow_down",
                    "Wait at least " + interval + " seconds between requests");
        }
    }

    private static OAuthProtocolException invalidDeviceCode() {
        return new OAuthProtocolException(400, "invalid_grant", "Invalid device code");
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    public record IssuedDeviceCode(
            String deviceCode,
            String userCode,
            String verificationUri,
            long expiresIn,
            long interval) {

        @Override
        public String toString() {
            return "IssuedDeviceCode[expiresIn=" + expiresIn + "]";
        }
    }

    public record PendingDevice(UUID id, String clientId, String clientName, String scope, String userCode) {

        @Override
        public String toString() {
            return "PendingDevice[id=" + id + ", clientId=" + clientId + "]";
        }
    }
}
