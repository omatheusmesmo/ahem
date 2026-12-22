package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "user_invitation")
public class InvitationEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(nullable = false, length = 320)
    public String email;

    @Column(name = "role_ceiling", nullable = false, length = 32)
    public String roleCeiling;

    @Column(name = "token_hash", nullable = false, length = 64)
    public String tokenHash;

    @Column(name = "created_by", nullable = false)
    public UUID createdBy;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "accepted_at")
    public Instant acceptedAt;

    @Column(name = "accepted_user_id")
    public UUID acceptedUserId;

    @Column(name = "revoked_at")
    public Instant revokedAt;
}
