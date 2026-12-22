package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "oauth_authorization_code")
public class OAuthAuthorizationCodeEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false)
    public UUID ownerUserId;

    @Column(name = "code_hash", nullable = false, length = 64)
    public String codeHash;

    @Column(name = "client_id", nullable = false, length = 128)
    public String clientId;

    @Column(name = "redirect_uri", nullable = false, length = 2048)
    public String redirectUri;

    @Column(name = "code_challenge", nullable = false, length = 128)
    public String codeChallenge;

    @Column(name = "code_challenge_method", nullable = false, length = 16)
    public String codeChallengeMethod;

    @Column(length = 2048)
    public String resource;

    @Column(nullable = false, length = 32)
    public String role;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "consumed_at")
    public Instant consumedAt;
}
