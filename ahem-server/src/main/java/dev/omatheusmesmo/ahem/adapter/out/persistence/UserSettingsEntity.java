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
@Table(name = "user_settings")
public class UserSettingsEntity extends PanacheEntityBase {

    @Id
    @Column(name = "owner_user_id")
    public UUID ownerUserId;

    @Column(name = "x_monthly_budget_usd", precision = 12, scale = 4)
    public BigDecimal xMonthlyBudgetUsd;

    @Column(name = "webhook_provider", length = 32)
    public String webhookProvider;

    @Column(name = "webhook_ciphertext")
    public byte[] webhookCiphertext;

    @Column(name = "webhook_nonce")
    public byte[] webhookNonce;

    @Column(name = "webhook_key_version")
    public Integer webhookKeyVersion;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
