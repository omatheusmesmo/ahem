package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "passkey_credential")
public class PasskeyCredentialEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    @Column(name = "credential_id", nullable = false, length = 1364)
    public String credentialId;

    @Column(name = "aaguid", nullable = false)
    public UUID aaguid;

    @Column(name = "public_key", nullable = false, columnDefinition = "text")
    public String publicKey;

    @Column(name = "algorithm", nullable = false)
    public long algorithm;

    @Column(name = "signature_counter", nullable = false)
    public long signatureCounter;

    @Column(name = "label", nullable = false, length = 64)
    public String label;

    @Column(name = "relying_party_id", nullable = false, length = 253)
    public String relyingPartyId;

    /** The names of {@code PasskeyTransport}, comma separated. */
    @Column(name = "transports", nullable = false, length = 64)
    public String transports;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "last_used_at")
    public Instant lastUsedAt;
}
