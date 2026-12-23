package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;

/**
 * Every change of a row is one statement with its condition, so that of two concurrent requests only one can use a
 * challenge or move a counter.
 */
@ApplicationScoped
class PasskeyRepositoryAdapter implements PasskeyRepository {

    private static final String RECORD_CHALLENGE = """
            insert into passkey_ceremony (id, user_id, ceremony_type, challenge_hash, expires_at)
            values (:id, :userId, :type, :challengeHash, :expiresAt)
            on conflict (challenge_hash) do nothing
            """;

    /*
     * Not one upsert: under row level security, a conflict with the row of another user would fail the statement
     * instead of changing nothing.
     */
    private static final String EXTEND_CHALLENGE = """
            update passkey_ceremony set expires_at = greatest(expires_at, :expiresAt)
            where challenge_hash = :challengeHash and user_id = :userId and ceremony_type = :type and used_at is null
            """;

    private static final String SAVE = """
            insert into passkey_credential
                (id, user_id, credential_id, aaguid, public_key, algorithm, signature_counter, label,
                 relying_party_id, transports, created_at)
            values (:id, :userId, :credentialId, :aaguid, :publicKey, :algorithm, :counter, :label,
                 :relyingPartyId, :transports, :createdAt)
            on conflict (credential_id) do nothing
            """;

    private final PanachePasskeyCeremonyRepository ceremonies;
    private final PanachePasskeyCredentialRepository credentials;
    private final EntityManager entityManager;

    PasskeyRepositoryAdapter(PanachePasskeyCeremonyRepository ceremonies,
            PanachePasskeyCredentialRepository credentials, EntityManager entityManager) {
        this.ceremonies = ceremonies;
        this.credentials = credentials;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public boolean recordChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant expiresAt) {
        String challengeHash = hash(challenge);
        int recorded = entityManager.createNativeQuery(RECORD_CHALLENGE)
                .setParameter("id", UUID.randomUUID())
                .setParameter("userId", userId)
                .setParameter("type", type.name())
                .setParameter("challengeHash", challengeHash)
                .setParameter("expiresAt", expiresAt)
                .executeUpdate();
        return recorded == 1 || entityManager.createNativeQuery(EXTEND_CHALLENGE)
                .setParameter("userId", userId)
                .setParameter("type", type.name())
                .setParameter("challengeHash", challengeHash)
                .setParameter("expiresAt", expiresAt)
                .executeUpdate() == 1;
    }

    @Override
    @Transactional
    public boolean consumeChallenge(String challenge, UUID userId, PasskeyCeremonyType type, Instant now) {
        return ceremonies.update("usedAt = ?1 where challengeHash = ?2 and userId = ?3 and type = ?4"
                + " and usedAt is null and expiresAt > ?1", now, hash(challenge), userId, type) == 1;
    }

    @Override
    @Transactional
    public boolean save(Passkey passkey) {
        PasskeyCredential credential = passkey.credential();
        return entityManager.createNativeQuery(SAVE)
                .setParameter("id", passkey.id())
                .setParameter("userId", credential.userId())
                .setParameter("credentialId", credential.credentialId())
                .setParameter("aaguid", credential.aaguid())
                .setParameter("publicKey", credential.publicKey())
                .setParameter("algorithm", credential.algorithm())
                .setParameter("counter", credential.counter())
                .setParameter("label", passkey.label())
                .setParameter("relyingPartyId", passkey.relyingPartyId())
                .setParameter("transports", passkey.transports()
                        .stream()
                        .sorted()
                        .map(Enum::name)
                        .collect(Collectors.joining(",")))
                .setParameter("createdAt", passkey.createdAt())
                .executeUpdate() == 1;
    }

    @Override
    @AcrossOwners
    @Transactional
    public Optional<Passkey> findByCredentialIdAcrossOwners(String credentialId) {
        return credentials.find("credentialId", credentialId)
                .firstResultOptional()
                .map(PasskeyRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Passkey> findByUserId(UUID userId) {
        return credentials.find("userId = ?1 order by createdAt, id", userId)
                .page(0, MAX_PER_USER)
                .list()
                .stream()
                .map(PasskeyRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean delete(UUID userId, UUID passkeyId) {
        return credentials.delete("userId = ?1 and id = ?2", userId, passkeyId) == 1;
    }

    @Override
    @Transactional
    public boolean recordUse(UUID userId, String credentialId, long counter, Instant usedAt) {
        return credentials.update("signatureCounter = ?1, lastUsedAt = ?2 where credentialId = ?3 and userId = ?4"
                + " and (signatureCounter < ?1 or (signatureCounter = 0 and ?1 = 0))", counter, usedAt, credentialId,
                userId) == 1;
    }

    private static Passkey toDomain(PasskeyCredentialEntity entity) {
        PasskeyCredential credential = new PasskeyCredential(entity.credentialId, entity.userId, entity.aaguid,
                entity.publicKey, entity.algorithm, entity.signatureCounter);
        Set<PasskeyTransport> transports = Arrays.stream(entity.transports.split(","))
                .filter(name -> !name.isEmpty())
                .map(PasskeyTransport::valueOf)
                .collect(Collectors.toSet());
        return new Passkey(entity.id, credential, entity.label, entity.relyingPartyId, transports, entity.createdAt,
                entity.lastUsedAt);
    }

    private static String hash(String challenge) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(challenge.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
