package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "web_session")
public class WebSessionEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "token_hash", nullable = false, length = 64)
    public String tokenHash;

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    @Column(name = "session_version", nullable = false)
    public int sessionVersion;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "last_seen_at", nullable = false)
    public Instant lastSeenAt;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "sign_in_address", nullable = false, length = 64)
    public String signInAddress;

    @Column(name = "last_seen_address", nullable = false, length = 64)
    public String lastSeenAddress;

    @Column(name = "user_agent", length = 200)
    public String userAgent;

    @Column(name = "step_up_at")
    public Instant stepUpAt;

    @Column(name = "step_up_address", length = 64)
    public String stepUpAddress;

    @Column(name = "revoked_at")
    public Instant revokedAt;
}
