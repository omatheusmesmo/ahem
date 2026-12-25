package dev.omatheusmesmo.ahem.adapter.out.persistence;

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
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class SocialAccountRepositoryAdapter implements SocialAccountRepository {

    static final String DISCONNECTED_PREFIX = "gone:";

    private final PanacheSocialAccountRepository accounts;
    private final Clock clock;

    SocialAccountRepositoryAdapter(PanacheSocialAccountRepository accounts, Clock clock) {
        this.accounts = accounts;
        this.clock = clock;
    }

    @Override
    @Transactional
    public SocialAccount save(SocialAccount account) {
        SocialAccountEntity entity = accounts.findById(account.id());
        if (entity == null) {
            entity = new SocialAccountEntity();
            entity.id = account.id();
            entity.ownerUserId = account.ownerId();
            entity.createdAt = account.createdAt();
        }
        entity.network = account.network();
        entity.externalId = account.externalId();
        entity.handle = account.handle();
        entity.displayName = account.displayName();
        entity.status = account.status();
        entity.updatedAt = account.updatedAt();
        entity.grantedScopes = account.grantedScopes();
        entity.networkAppId = account.networkAppId();
        entity.longPosts = account.longPosts();
        accounts.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findById(UUID ownerId, UUID id) {
        return accounts.find("id = ?1 and ownerUserId = ?2 and disconnectedAt is null", id, ownerId).firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<SocialAccount> findByIdForUpdateAcrossOwners(UUID id) {
        return accounts.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE)
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByNetworkAndExternalId(UUID ownerId, Network network, String externalId) {
        return accounts.find("ownerUserId = ?1 and network = ?2 and externalId = ?3", ownerId, network, externalId)
                .firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<SocialAccount> list(UUID ownerId, PageRequest page) {
        return accounts.find("ownerUserId = ?1 and disconnectedAt is null", Sort.descending("createdAt").and("id"),
                ownerId)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listActiveByNetwork(UUID ownerId, Network network) {
        return accounts.find("ownerUserId = ?1 and network = ?2 and status = ?3 and disconnectedAt is null", ownerId, network,
                AccountStatus.ACTIVE)
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listByStatus(UUID ownerId, AccountStatus status, PageRequest page) {
        return accounts
                .find("ownerUserId = ?1 and status = ?2 and disconnectedAt is null", Sort.ascending("createdAt").and("id"),
                        ownerId,
                        status)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean deleteById(UUID ownerId, UUID id) {
        SocialAccountEntity entity = accounts
                .find("id = ?1 and ownerUserId = ?2 and disconnectedAt is null", id, ownerId)
                .firstResult();
        if (entity == null) {
            return false;
        }
        if (PublicationEntity.count("accountId", id) == 0) {
            accounts.delete(entity);
            return true;
        }
        if (entity.network == Network.LINKEDIN) {
            forgetPublicationsAtTheNetwork(id);
        }
        Instant now = clock.instant();
        entity.externalId = DISCONNECTED_PREFIX + sha256(entity.externalId) + ":" + entity.id;
        entity.handle = "";
        entity.displayName = "";
        entity.grantedScopes = null;
        entity.longPosts = false;
        entity.longPostsCheckedAt = null;
        entity.networkAppId = null;
        entity.disconnectedAt = now;
        entity.updatedAt = now;
        return true;
    }

    /** LinkedIn publication URNs and permalinks go with the account (ADR 0002). */
    private void forgetPublicationsAtTheNetwork(UUID accountId) {
        PublicationStepEntity.update("externalRef = null, state = null where publicationId in "
                + "(select p.id from PublicationEntity p where p.accountId = ?1)", accountId);
        PublicationEntity.update("externalId = null, permalink = null where accountId = ?1", accountId);
    }

    @Override
    @Transactional
    public boolean lockConnected(UUID id) {
        SocialAccountEntity entity = accounts.findById(id, LockModeType.PESSIMISTIC_WRITE);
        return entity != null && entity.disconnectedAt == null;
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean claimLongPostsCheckAcrossOwners(UUID id, Instant now, Duration interval) {
        SocialAccountEntity entity = accounts.findById(id, LockModeType.PESSIMISTIC_WRITE);
        if (entity == null || entity.disconnectedAt != null
                || entity.longPostsCheckedAt != null && entity.longPostsCheckedAt.plus(interval).isAfter(now)) {
            return false;
        }
        entity.longPostsCheckedAt = now;
        return true;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<SocialAccount> findByIdAcrossOwners(UUID id) {
        return accounts.findByIdOptional(id)
                .filter(entity -> entity.disconnectedAt == null)
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<SocialAccount> listAcrossOwners(PageRequest page) {
        return accounts.find("disconnectedAt is null", Sort.descending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean isSharedThroughInstanceAppAcrossOwners(UUID ownerId, Network network, String externalId) {
        return accounts.count("ownerUserId <> ?1 and network = ?2 and externalId = ?3 and networkAppId is null",
                ownerId, network, externalId) > 0;
    }

    @Override
    @AcrossOwners
    @Transactional
    public Optional<Instant> expiryWarnedForAcrossOwners(UUID id) {
        return accounts.findByIdOptional(id).map(entity -> entity.expiryWarnedFor);
    }

    @Override
    @AcrossOwners
    @Transactional
    public void markExpiryWarnedAcrossOwners(UUID id, Instant expiresAt) {
        accounts.findByIdOptional(id).ifPresent(entity -> entity.expiryWarnedFor = expiresAt);
    }

    private static SocialAccount toDomain(SocialAccountEntity entity) {
        return new SocialAccount(entity.id, entity.ownerUserId, entity.network, entity.externalId, entity.handle,
                entity.displayName,
                entity.status, entity.createdAt, entity.updatedAt, entity.grantedScopes,
                entity.networkAppId, entity.longPosts);
    }
}
