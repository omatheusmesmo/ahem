package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.domain.OAuthToken;
import dev.omatheusmesmo.ahem.domain.OAuthTokenKind;

@ApplicationScoped
class OAuthTokenRepositoryAdapter implements OAuthTokenRepository {

    private final PanacheOAuthTokenRepository tokens;

    OAuthTokenRepositoryAdapter(PanacheOAuthTokenRepository tokens) {
        this.tokens = tokens;
    }

    @Override
    @Transactional
    public OAuthToken save(OAuthToken token) {
        OAuthTokenEntity entity = new OAuthTokenEntity();
        entity.id = token.id();
        entity.grantId = token.grantId();
        entity.tokenHash = token.tokenHash();
        entity.kind = token.kind().name();
        entity.generation = token.generation();
        entity.createdAt = token.createdAt();
        entity.expiresAt = token.expiresAt();
        entity.rotatedAt = token.rotatedAt();
        entity.revokedAt = token.revokedAt();
        tokens.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<OAuthToken> findByTokenHash(String tokenHash) {
        return tokens.find("tokenHash", tokenHash).firstResultOptional()
                .map(OAuthTokenRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public boolean markRotated(UUID id, Instant rotatedAt) {
        return tokens.update("rotatedAt = ?1 where id = ?2 and rotatedAt is null and revokedAt is null", rotatedAt, id) == 1;
    }

    @Override
    @Transactional
    public void revokeAllForGrant(UUID grantId, Instant revokedAt) {
        tokens.update("revokedAt = ?1 where grantId = ?2 and revokedAt is null", revokedAt, grantId);
    }

    @Override
    @Transactional
    public void revokeAll(Instant revokedAt) {
        tokens.update("revokedAt = ?1 where revokedAt is null", revokedAt);
    }

    @Override
    @Transactional
    public int revokeAllForOwner(UUID ownerUserId, Instant revokedAt) {
        return tokens.update("revokedAt = ?1 where revokedAt is null and grantId in"
                + " (select g.id from OAuthGrantEntity g where g.ownerUserId = ?2)", revokedAt, ownerUserId);
    }

    private static OAuthToken toDomain(OAuthTokenEntity entity) {
        return new OAuthToken(entity.id, entity.grantId, entity.tokenHash, OAuthTokenKind.valueOf(entity.kind),
                entity.generation, entity.createdAt, entity.expiresAt, entity.rotatedAt, entity.revokedAt);
    }
}
