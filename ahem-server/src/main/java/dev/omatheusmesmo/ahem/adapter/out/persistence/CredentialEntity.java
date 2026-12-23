package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.CredentialKind;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "credential")
public class CredentialEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "account_id", nullable = false)
    public UUID accountId;

    @Column(name = "owner_user_id", nullable = false)
    public UUID ownerUserId;

    @Column(name = "aad_version", nullable = false)
    public int aadVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public CredentialKind kind;

    @Column(nullable = false, length = 32)
    public String provider;

    @Column(nullable = false)
    public byte[] ciphertext;

    @Column(nullable = false)
    public byte[] nonce;

    @Column(name = "key_version", nullable = false)
    public int keyVersion;

    @Column(name = "expires_at")
    public Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
