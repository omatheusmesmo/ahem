package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Instant;
import java.util.UUID;

/**
 * Authenticated web UI session state extracted from the encrypted {@code ahem-session} cookie.
 */
public record WebSessionInfo(
        UUID sessionId,
        UUID userId,
        String username,
        int sessionVersion,
        Instant createdAt,
        Instant lastActiveAt,
        Instant lastTotpVerifiedAt,
        boolean totpEnrolled) {

    public WebSessionInfo withLastActiveAt(Instant now) {
        return new WebSessionInfo(sessionId, userId, username, sessionVersion, createdAt, now, lastTotpVerifiedAt,
                totpEnrolled);
    }

    public WebSessionInfo withTotpVerified(Instant now, boolean enrolled) {
        return new WebSessionInfo(sessionId, userId, username, sessionVersion, createdAt, now, now, enrolled);
    }

    public WebSessionInfo withSessionVersion(int nextSessionVersion) {
        return new WebSessionInfo(sessionId, userId, username, nextSessionVersion, createdAt, lastActiveAt,
                lastTotpVerifiedAt, totpEnrolled);
    }

    public WebSessionInfo withTotpReplaced(int nextSessionVersion, Instant now) {
        return new WebSessionInfo(sessionId, userId, username, nextSessionVersion, createdAt, now, now, true);
    }
}
