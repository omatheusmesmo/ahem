package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "manual_task")
public class ManualTaskEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    public UUID ownerUserId;

    @Column(name = "publication_id", nullable = false)
    public UUID publicationId;

    @Column(nullable = false, length = 64)
    public String kind;

    @Column(nullable = false, length = 256)
    public String title;

    @Column(nullable = false, columnDefinition = "text")
    public String instructions;

    @Column(length = 2048)
    public String link;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    public ManualTaskStatus status;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "completed_at")
    public Instant completedAt;
}
