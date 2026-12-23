package dev.omatheusmesmo.ahem.application.vault;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

/**
 * Resumable, idempotent migration of encrypted credentials and admin TOTP secrets to the active
 * {@link KeyProvider}. Each row is committed in its own transaction so an interruption mid-way
 * leaves already-migrated rows intact and re-running picks up only the remaining rows.
 */
@ApplicationScoped
public class VaultMigrationService {

    private static final Logger LOG = Logger.getLogger(VaultMigrationService.class);
    private static final int MIGRATION_BATCH = 50;

    private final CredentialRepository credentials;
    private final EncryptedCredentialVault vault;
    private final AppUserService users;
    private final NetworkAppService apps;
    private final UserSettingsService userSettings;
    private final KeyProvider keyProvider;

    @Inject
    public VaultMigrationService(
            CredentialRepository credentials,
            EncryptedCredentialVault vault,
            AppUserService users,
            NetworkAppService apps,
            UserSettingsService userSettings,
            KeyProvider keyProvider) {
        this.credentials = credentials;
        this.vault = vault;
        this.users = users;
        this.apps = apps;
        this.userSettings = userSettings;
        this.keyProvider = keyProvider;
    }

    @AcrossOwners
    public VaultMigration migrate(String sourceProvider) {
        String targetProvider = keyProvider.providerId();
        int targetKeyVersion = keyProvider.activeVersion();
        String source = sourceProvider == null || sourceProvider.isBlank() ? null : sourceProvider.strip();

        int credentialsMigrated = 0;
        List<EncryptedCredential> batch = nextBatch(source, targetProvider, targetKeyVersion);
        while (!batch.isEmpty()) {
            for (EncryptedCredential row : batch) {
                vault.migrateOne(row);
                credentialsMigrated++;
            }
            batch = nextBatch(source, targetProvider, targetKeyVersion);
        }

        int totpMigrated = users != null ? users.migrateTotpSecrets(source) : 0;
        credentialsMigrated += apps.reencrypt(source) + userSettings.reencrypt(source);
        long remainingCredentials = countRemaining(source, targetProvider, targetKeyVersion)
                + apps.countNeedingReencryption(source)
                + userSettings.countNeedingReencryption(source);
        long remainingTotp = users != null ? users.countTotpSecretsNeedingMigration(source) : 0;

        LogFields.event("vault.migrated")
                .and(LogField.KEY_PROVIDER, targetProvider)
                .and(LogField.KEY_VERSION, targetKeyVersion)
                .and(LogField.CREDENTIALS, credentialsMigrated)
                .and(LogField.TOTP_SECRETS, totpMigrated)
                .and(LogField.REMAINING, remainingCredentials + remainingTotp)
                .log(LOG, Level.INFO, "vault migrated");
        return new VaultMigration(targetProvider, targetKeyVersion, credentialsMigrated, totpMigrated,
                Math.toIntExact(remainingCredentials + remainingTotp));
    }

    private List<EncryptedCredential> nextBatch(String source, String targetProvider, int targetKeyVersion) {
        if (source == null) {
            return credentials.findNotEncryptedWith(targetProvider, targetKeyVersion, MIGRATION_BATCH);
        }
        Integer excludeVersion = source.equals(targetProvider) ? targetKeyVersion : null;
        return credentials.findByProvider(source, excludeVersion, MIGRATION_BATCH);
    }

    private long countRemaining(String source, String targetProvider, int targetKeyVersion) {
        if (source == null) {
            return credentials.countNotEncryptedWith(targetProvider, targetKeyVersion);
        }
        Integer excludeVersion = source.equals(targetProvider) ? targetKeyVersion : null;
        return credentials.countByProvider(source, excludeVersion);
    }
}
