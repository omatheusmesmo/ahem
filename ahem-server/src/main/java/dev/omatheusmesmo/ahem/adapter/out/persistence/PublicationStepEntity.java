package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "publication_step")
public class PublicationStepEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "publication_id", nullable = false)
    public UUID publicationId;

    @Column(nullable = false)
    public int position;

    @Column(nullable = false, length = 64)
    public String action;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public PublicationStepStatus status;

    @Column(name = "external_ref", length = 512)
    public String externalRef;

    @Column(columnDefinition = "text")
    public String state;

    @Column(nullable = false)
    public int attempts;

    @Column(name = "wait_count", nullable = false)
    public int waitCount;

    @Column(name = "next_attempt_at")
    public Instant nextAttemptAt;

    @Column(name = "last_error", columnDefinition = "text")
    public String lastError;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
