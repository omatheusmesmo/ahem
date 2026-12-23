package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "publication")
public class PublicationEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    public UUID ownerUserId;

    @Column(name = "post_id")
    public UUID postId;

    @Column(name = "account_id", nullable = false)
    public UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public Network network;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public PublicationFormat format;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public PublicationStatus status;

    @Column(name = "scheduled_at")
    public Instant scheduledAt;

    @Column(name = "approved_at")
    public Instant approvedAt;

    @Column(name = "published_at")
    public Instant publishedAt;

    @Column(name = "external_id")
    public String externalId;

    @Column(length = 2048)
    public String permalink;

    @Column(name = "failure_reason", columnDefinition = "text")
    public String failureReason;

    @Column(name = "ai_generated", nullable = false)
    public boolean aiGenerated;

    @Column(name = "made_for_kids")
    public Boolean madeForKids;

    @Column(name = "estimated_cost_usd", precision = 12, scale = 6)
    public BigDecimal estimatedCostUsd;

    @Column(name = "locked_until")
    public Instant lockedUntil;

    @Column(name = "locked_by", length = 128)
    public String lockedBy;

    @Column(name = "composition_revision")
    public Long compositionRevision;

    @Column(nullable = false)
    public boolean customized;

    @Version
    @Column(nullable = false)
    public long version;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @OneToMany(mappedBy = "publication", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<PublicationItemEntity> items = new ArrayList<>();
}
