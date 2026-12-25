package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "oauth_device_authorization")
public class DeviceAuthorizationEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "device_code_hash", nullable = false, length = 64)
    public String deviceCodeHash;

    @Column(name = "user_code_hash", nullable = false, length = 64)
    public String userCodeHash;

    @Column(name = "client_id", nullable = false, length = 128)
    public String clientId;

    @Column(length = 256)
    public String scope;

    @Column(length = 2048)
    public String resource;

    @Column(nullable = false, length = 16)
    public String status;

    @Column(name = "owner_user_id")
    public UUID ownerUserId;

    @Column(length = 32)
    public String role;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "interval_seconds", nullable = false)
    public int intervalSeconds;

    @Column(name = "last_polled_at")
    public Instant lastPolledAt;
}
