package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "youtube_quota_usage")
public class YouTubeQuotaUsageEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "account_id", nullable = false)
    public UUID accountId;

    @Column(name = "quota_date", nullable = false)
    public LocalDate quotaDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    public YouTubeQuotaBucket bucket;

    @Column(name = "units_used", nullable = false)
    public int unitsUsed;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
