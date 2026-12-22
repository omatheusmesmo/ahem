package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.OAuthAuthorizationCodeRepository;
import dev.omatheusmesmo.ahem.domain.OAuthAuthorizationCode;
import dev.omatheusmesmo.ahem.domain.Role;

@ApplicationScoped
class OAuthAuthorizationCodeRepositoryAdapter implements OAuthAuthorizationCodeRepository {

    private final PanacheOAuthAuthorizationCodeRepository codes;

    OAuthAuthorizationCodeRepositoryAdapter(PanacheOAuthAuthorizationCodeRepository codes) {
        this.codes = codes;
    }

    @Override
    @Transactional
    public OAuthAuthorizationCode save(OAuthAuthorizationCode code) {
        OAuthAuthorizationCodeEntity entity = new OAuthAuthorizationCodeEntity();
        entity.id = code.id();
        entity.ownerUserId = code.ownerUserId();
        entity.codeHash = code.codeHash();
        entity.clientId = code.clientId();
        entity.redirectUri = code.redirectUri();
        entity.codeChallenge = code.codeChallenge();
        entity.codeChallengeMethod = code.codeChallengeMethod();
        entity.resource = code.resource();
        entity.role = code.role().name();
        entity.createdAt = code.createdAt();
        entity.expiresAt = code.expiresAt();
        entity.consumedAt = code.consumedAt();
        codes.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<OAuthAuthorizationCode> findByCodeHash(String codeHash) {
        return codes.find("codeHash", codeHash).firstResultOptional()
                .map(OAuthAuthorizationCodeRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public boolean markConsumed(UUID id, Instant consumedAt) {
        return codes.update("consumedAt = ?1 where id = ?2 and consumedAt is null", consumedAt, id) == 1;
    }

    @Override
    @Transactional
    public void consumeAll(Instant consumedAt) {
        codes.update("consumedAt = ?1 where consumedAt is null", consumedAt);
    }

    @Override
    @Transactional
    public int consumeAllForOwner(UUID ownerUserId, Instant consumedAt) {
        return codes.update("consumedAt = ?1 where consumedAt is null and ownerUserId = ?2", consumedAt, ownerUserId);
    }

    private static OAuthAuthorizationCode toDomain(OAuthAuthorizationCodeEntity entity) {
        return new OAuthAuthorizationCode(entity.id, entity.ownerUserId, entity.codeHash, entity.clientId, entity.redirectUri,
                entity.codeChallenge, entity.codeChallengeMethod, entity.resource, Role.valueOf(entity.role),
                entity.createdAt, entity.expiresAt, entity.consumedAt);
    }
}
