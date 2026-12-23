package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

/** A challenge issued to a user. Only its SHA-256 is stored. */
@Entity
@Table(name = "passkey_ceremony")
public class PasskeyCeremonyEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "ceremony_type", nullable = false, length = 32)
    public PasskeyCeremonyType type;

    @Column(name = "challenge_hash", nullable = false, length = 64)
    public String challengeHash;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "used_at")
    public Instant usedAt;
}
