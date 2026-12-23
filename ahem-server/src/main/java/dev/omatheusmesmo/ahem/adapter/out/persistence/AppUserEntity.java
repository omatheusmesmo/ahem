package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

/**
 * {@code @DynamicUpdate} keeps a sign-in that read the row before a lock down from writing the old
 * {@code session_version} back: only the columns it changed are updated.
 */
@Entity
@DynamicUpdate
@Table(name = "app_user")
public class AppUserEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(nullable = false, length = 128)
    public String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    public String passwordHash;

    @Column(name = "totp_provider", length = 32)
    public String totpProvider;

    @Column(name = "totp_secret_enc")
    public byte[] totpSecretEnc;

    @Column(name = "totp_secret_nonce")
    public byte[] totpSecretNonce;

    @Column(name = "totp_key_version")
    public Integer totpKeyVersion;

    @Column(name = "totp_enabled", nullable = false)
    public boolean totpEnabled;

    @Column(name = "totp_last_step")
    public Long totpLastStep;

    @Column(name = "passkey_only", nullable = false)
    public boolean passkeyOnly;

    @Column(name = "session_version", nullable = false)
    public int sessionVersion;

    @Column(name = "failed_attempts", nullable = false)
    public int failedAttempts;

    @Column(name = "locked_until")
    public Instant lockedUntil;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @Column(name = "display_name", length = 255)
    public String displayName;

    @Column(length = 320)
    public String email;

    @Column(name = "instance_role", nullable = false, length = 32)
    public String instanceRole;

    @Column(name = "role_ceiling", nullable = false, length = 32)
    public String roleCeiling;

    @Column(nullable = false, length = 32)
    public String status;

    @Column(name = "disabled_at")
    public Instant disabledAt;
}
