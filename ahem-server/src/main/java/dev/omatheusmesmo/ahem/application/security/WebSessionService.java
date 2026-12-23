package dev.omatheusmesmo.ahem.application.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.WebSessionRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.WebSession;

/**
 * The server side of web sessions: which ones exist, which are revoked, and whether their second factor
 * verification still counts. Nothing is cached, so a revocation applies to the next request.
 */
@ApplicationScoped
public class WebSessionService {

    static final Duration LAST_SEEN_INTERVAL = Duration.ofMinutes(1);
    static final int MAX_ADDRESS = 64;
    static final int MAX_USER_AGENT = 200;

    private final OwnerScope ownerScope;

    private final WebSessionRepository sessions;
    private final WebSecurityConfig config;
    private final AuditService audit;
    private final Clock clock;

    public WebSessionService(WebSessionRepository sessions, WebSecurityConfig config, AuditService audit,
            Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.sessions = sessions;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param token the secret value the cookie carries
     * @param stepUpAt when the second factor was verified at sign-in, null without one
     */
    @Transactional
    public void open(UUID token, AppUser user, Instant stepUpAt, String clientAddress, String userAgent) {
        Instant now = clock.instant();
        String address = address(clientAddress);
        ownerScope.actingAs(user.id(), () -> {
            sessions.create(new WebSession(UUID.randomUUID(), hash(token), user.id(), user.sessionVersion(), now, now,
                    expiry(now, now), address, address, userAgent(userAgent), stepUpAt,
                    stepUpAt == null ? null : address, null));
            return null;
        });
    }

    /**
     * The session of a request, empty when it is unknown or revoked. A request from another address than the one
     * of the last second factor verification drops that verification for good.
     */
    @Transactional
    public Optional<WebSession> resume(UUID token, AppUser user, String clientAddress) {
        Optional<WebSession> found = sessions.findByTokenHash(hash(token))
                .filter(session -> !session.isRevoked() && session.userId().equals(user.id()));
        if (found.isEmpty()) {
            return found;
        }
        WebSession session = found.get();
        Instant now = clock.instant();
        String address = address(clientAddress);
        if (session.stepUpAt() != null && !address.equals(session.stepUpAddress())) {
            if (sessions.voidStepUp(session.id(), address)) {
                audit.recordFor(user.id(), user.username(), "web", "STEP_UP_VOIDED", session.id().toString(),
                        "SUCCESS", clientAddress);
            }
            session = session.withoutStepUp();
        }
        Instant notAfter = now.minus(LAST_SEEN_INTERVAL);
        if (!session.lastSeenAt().isAfter(notAfter)) {
            sessions.touch(session.id(), now, address, expiry(session.createdAt(), now), notAfter);
        }
        return Optional.of(session);
    }

    @Transactional
    public void recordStepUp(UUID token, String clientAddress) {
        sessions.findByTokenHash(hash(token))
                .ifPresent(session -> sessions.recordStepUp(session.id(), clock.instant(), address(clientAddress)));
    }

    /**
     * Keeps the current session alive when the session version of its user moved on, as when the authenticator is
     * replaced, which counts as a second factor verification.
     */
    @Transactional
    public void carryOver(UUID token, int sessionVersion, String clientAddress) {
        sessions.findByTokenHash(hash(token)).ifPresent(session -> {
            sessions.changeSessionVersion(session.id(), sessionVersion);
            sessions.recordStepUp(session.id(), clock.instant(), address(clientAddress));
        });
    }

    /**
     * Keeps the current session alive when the session version of its user moved on, without counting it as a
     * second factor verification.
     */
    @Transactional
    public void keep(UUID token, int sessionVersion) {
        sessions.findByTokenHash(hash(token))
                .ifPresent(session -> sessions.changeSessionVersion(session.id(), sessionVersion));
    }

    /** Ends the session of a plain sign out, so that a copy of its cookie stops working too. */
    @Transactional
    public void signOut(UUID token) {
        sessions.findByTokenHash(hash(token)).ifPresent(session -> sessions.revoke(session.id(), clock.instant()));
    }

    @Transactional
    public List<WebSessionRepository.Listed> list(Optional<UUID> userId, PageRequest page) {
        Instant now = clock.instant();
        return userId.map(id -> sessions.findActiveOfUser(id, now, page))
                .orElseGet(() -> sessions.findActive(now, page));
    }

    /** Whether {@code session} is the one of this cookie value. */
    public boolean isSessionOf(WebSession session, UUID token) {
        return session.tokenHash().equals(hash(token));
    }

    /** Whether {@code sessionId} names the session of this cookie value. */
    @Transactional
    public boolean isCurrent(UUID sessionId, UUID token) {
        return sessions.findById(sessionId).filter(session -> isSessionOf(session, token)).isPresent();
    }

    /**
     * @throws ResourceNotFoundException when the user has no such session, also when it belongs to somebody else
     */
    @Transactional
    public void revokeOwn(UUID userId, UUID sessionId, String actor, String clientAddress) {
        WebSession session = sessions.findById(sessionId)
                .filter(found -> found.userId().equals(userId))
                .orElseThrow(() -> unknown(sessionId));
        revoke(session, actor, "web", clientAddress);
    }

    /** For an instance administrator: any session of any user. */
    @Transactional
    public void revokeAny(UUID sessionId, String actor, String actorType, String clientAddress) {
        WebSession session = sessions.findById(sessionId).orElseThrow(() -> unknown(sessionId));
        revoke(session, actor, actorType, clientAddress);
    }

    private void revoke(WebSession session, String actor, String actorType, String clientAddress) {
        if (sessions.revoke(session.id(), clock.instant())) {
            audit.recordInCurrentTransaction(actor, actorType, "SESSION_REVOKED", session.id().toString(),
                    "SUCCESS", clientAddress);
        }
    }

    private static ResourceNotFoundException unknown(UUID sessionId) {
        return new ResourceNotFoundException("There is no session " + sessionId);
    }

    /**
     * When the row stops mattering: the cookie of the session cannot be valid after this, whichever timeout ends
     * it first. The interval covers the last seen time lagging behind the cookie.
     */
    private Instant expiry(Instant createdAt, Instant lastSeenAt) {
        Instant absolute = createdAt.plus(config.session().absoluteTimeout());
        Instant idle = lastSeenAt.plus(config.session().idleTimeout()).plus(LAST_SEEN_INTERVAL);
        return idle.isBefore(absolute) ? idle : absolute;
    }

    private static String address(String clientAddress) {
        return clientAddress.length() > MAX_ADDRESS ? clientAddress.substring(0, MAX_ADDRESS) : clientAddress;
    }

    private static String userAgent(String header) {
        if (header == null) {
            return null;
        }
        StringBuilder clean = new StringBuilder();
        header.codePoints()
                .filter(point -> !Character.isISOControl(point))
                .limit(MAX_USER_AGENT)
                .forEach(clean::appendCodePoint);
        String value = clean.toString().strip();
        return value.isEmpty() ? null : value;
    }

    private static String hash(UUID token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.toString().getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
