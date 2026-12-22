package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.MetricSource;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "metric_snapshot")
public class MetricSnapshotEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    public UUID ownerUserId;

    @Column(name = "publication_id", nullable = false)
    public UUID publicationId;

    @Column(name = "captured_at", nullable = false)
    public Instant capturedAt;

    @Column(name = "reconfirmed_at")
    public Instant reconfirmedAt;

    @Column(name = "hours_after_publish")
    public Integer hoursAfterPublish;

    public Long impressions;

    public Long likes;

    public Long comments;

    public Long reposts;

    public Long saves;

    @Column(name = "profile_visits")
    public Long profileVisits;

    public Long follows;

    @Column(name = "link_clicks")
    public Long linkClicks;

    @Column(name = "video_views")
    public Long videoViews;

    @Column(name = "avg_watch_seconds", precision = 12, scale = 2)
    public BigDecimal avgWatchSeconds;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public MetricSource source;

    public String note;
}
