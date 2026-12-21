package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "x_read_cost")
public class XReadCostEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "account_id")
    public UUID accountId;

    @Column(name = "publication_id")
    public UUID publicationId;

    @Column(name = "tweet_count", nullable = false)
    public int tweetCount;

    @Column(name = "cost_usd", nullable = false, precision = 12, scale = 6)
    public BigDecimal costUsd;

    @Column(name = "recorded_at", nullable = false)
    public Instant recordedAt;
}
