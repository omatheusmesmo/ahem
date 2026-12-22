package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.InvitationRepository;
import dev.omatheusmesmo.ahem.domain.Invitation;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class InvitationRepositoryAdapter implements InvitationRepository {

    private final PanacheInvitationRepository invitations;

    InvitationRepositoryAdapter(PanacheInvitationRepository invitations) {
        this.invitations = invitations;
    }

    @Override
    @Transactional
    public void save(Invitation invitation) {
        InvitationEntity entity = new InvitationEntity();
        entity.id = invitation.id();
        entity.email = invitation.email();
        entity.roleCeiling = invitation.roleCeiling().name();
        entity.tokenHash = invitation.tokenHash();
        entity.createdBy = invitation.createdBy();
        entity.createdAt = invitation.createdAt();
        entity.expiresAt = invitation.expiresAt();
        entity.acceptedAt = invitation.acceptedAt();
        entity.acceptedUserId = invitation.acceptedUserId();
        entity.revokedAt = invitation.revokedAt();
        invitations.persist(entity);
    }

    @Override
    @Transactional
    public Optional<Invitation> findById(UUID id) {
        return invitations.findByIdOptional(id).map(InvitationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<Invitation> findByTokenHash(String tokenHash) {
        return invitations.find("tokenHash", tokenHash).firstResultOptional()
                .map(InvitationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Invitation> findPage(PageRequest page) {
        return invitations.findAll(Sort.descending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(InvitationRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean claim(UUID id, UUID acceptedUserId, Instant now) {
        return invitations.update("acceptedAt = ?1, acceptedUserId = ?2 where id = ?3 and acceptedAt is null"
                + " and revokedAt is null and expiresAt > ?1", now, acceptedUserId, id) == 1;
    }

    @Override
    @Transactional
    public boolean revoke(UUID id, Instant now) {
        return invitations.update("revokedAt = ?1 where id = ?2 and acceptedAt is null and revokedAt is null"
                + " and expiresAt > ?1", now, id) == 1;
    }

    @Override
    @Transactional
    public void revokePendingFor(String email, Instant now) {
        invitations.update("revokedAt = ?1 where lower(email) = lower(?2) and acceptedAt is null and revokedAt is null",
                now, email);
    }

    @Override
    @Transactional
    public void revokeAllPending(Instant now) {
        invitations.update("revokedAt = ?1 where acceptedAt is null and revokedAt is null", now);
    }

    @Override
    @Transactional
    public int revokePendingCreatedBy(UUID createdBy, Instant now) {
        return invitations.update("revokedAt = ?1 where createdBy = ?2 and acceptedAt is null and revokedAt is null"
                + " and expiresAt > ?1", now, createdBy);
    }

    private static Invitation toDomain(InvitationEntity entity) {
        return new Invitation(entity.id, entity.email, Role.valueOf(entity.roleCeiling), entity.tokenHash,
                entity.createdBy, entity.createdAt, entity.expiresAt, entity.acceptedAt, entity.acceptedUserId,
                entity.revokedAt);
    }
}
