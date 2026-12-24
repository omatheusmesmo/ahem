package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "user_network_app")
public class NetworkAppEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false)
    public UUID ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    public Network network;

    @Column(name = "client_id", nullable = false, length = 512)
    public String clientId;

    @Column(name = "configuration_id", length = 512)
    public String configurationId;

    @Column(nullable = false, length = 32)
    public String provider;

    @Column(name = "secret_ciphertext", nullable = false)
    public byte[] secretCiphertext;

    @Column(name = "secret_nonce", nullable = false)
    public byte[] secretNonce;

    @Column(name = "key_version", nullable = false)
    public int keyVersion;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
