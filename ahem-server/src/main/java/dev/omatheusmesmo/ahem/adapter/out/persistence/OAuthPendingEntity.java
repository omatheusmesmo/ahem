package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "oauth_pending")
public class OAuthPendingEntity extends PanacheEntityBase {

    @Id
    @Column(length = 128)
    public String state;

    @Column(name = "owner_user_id", nullable = false)
    public UUID ownerUserId;

    @Column(name = "web_session", nullable = false)
    public boolean webSession;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public Network network;

    @Column(name = "pkce_verifier", nullable = false, length = 128)
    public String pkceVerifier;

    @Column(name = "redirect_uri", nullable = false, length = 2048)
    public String redirectUri;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;
}
