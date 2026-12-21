package dev.omatheusmesmo.ahem.application.security.oauth;

import java.time.Instant;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;

/**
 * Commits grant family revocations in an independent transaction so refresh token reuse detection
 * persists even when the token endpoint rejects the request.
 */
@ApplicationScoped
public class OAuthGrantRevoker {

    private final OAuthGrantRepository grants;
    private final OAuthTokenRepository tokens;

    public OAuthGrantRevoker(OAuthGrantRepository grants, OAuthTokenRepository tokens) {
        this.grants = grants;
        this.tokens = tokens;
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean revokeFamily(UUID grantId, Instant now, String reason) {
        boolean found = grants.revoke(grantId, now, reason);
        if (found) {
            tokens.revokeAllForGrant(grantId, now);
        }
        return found;
    }
}
