package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "social_account")
public class SocialAccountEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false)
    public UUID ownerUserId;

    @Column(name = "network_app_id")
    public UUID networkAppId;

    @Column(name = "disconnected_at")
    public Instant disconnectedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public Network network;

    @Column(name = "external_id", nullable = false)
    public String externalId;

    @Column(nullable = false)
    public String handle;

    @Column(name = "display_name")
    public String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public AccountStatus status;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @Column(name = "expiry_warned_for")
    public Instant expiryWarnedFor;

    @Column(name = "granted_scopes")
    public String grantedScopes;

    @Column(name = "long_posts", nullable = false)
    public boolean longPosts;

    @Column(name = "long_posts_checked_at")
    public Instant longPostsCheckedAt;
}
