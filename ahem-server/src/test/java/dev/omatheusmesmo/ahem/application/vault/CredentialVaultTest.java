package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@AcrossOwners
@QuarkusTest
class CredentialVaultTest {

    private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
    private static final Instant EXPIRY = Instant.parse("2027-02-15T12:00:00Z");

    @Inject
    CredentialVault vault;

    @Inject
    CredentialRepository stored;

    @Inject
    SocialAccountRepository accounts;

    @Test
    void credentialSurvivesTheDatabaseEncryptedUnderTheActiveKey() {
        UUID account = newAccount();
        String token = "access-" + UUID.randomUUID();

        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(token), EXPIRY);

        Credential read = vault.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow();
        assertEquals(token, read.secret().reveal());
        assertEquals(EXPIRY, read.expiresAt());
        EncryptedCredential row = stored.find(account, CredentialKind.ACCESS_TOKEN).orElseThrow();
        assertEquals(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION, row.keyVersion());
        assertEquals(AesGcmCipher.NONCE_BYTES, row.nonce().length);
        assertTrue(vault.read(account, CredentialKind.REFRESH_TOKEN).isEmpty());
    }

    @Test
    void storingAgainReplacesTheRowInsteadOfAddingOne() {
        UUID account = newAccount();
        vault.store(account, CredentialKind.REFRESH_TOKEN, Secret.of("first"), EXPIRY);
        UUID rowId = stored.find(account, CredentialKind.REFRESH_TOKEN).orElseThrow().id();

        vault.store(account, CredentialKind.REFRESH_TOKEN, Secret.of("second"), null);

        Credential read = vault.read(account, CredentialKind.REFRESH_TOKEN).orElseThrow();
        assertEquals("second", read.secret().reveal());
        assertNull(read.expiresAt());
        assertEquals(rowId, stored.find(account, CredentialKind.REFRESH_TOKEN).orElseThrow().id());
    }

    @Test
    void deleteRemovesBothKindsOfOneAccountOnly() {
        UUID account = newAccount();
        UUID other = newAccount();
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("access"), null);
        vault.store(account, CredentialKind.REFRESH_TOKEN, Secret.of("refresh"), null);
        vault.store(other, CredentialKind.ACCESS_TOKEN, Secret.of("other"), null);

        vault.delete(account);

        assertTrue(vault.read(account, CredentialKind.ACCESS_TOKEN).isEmpty());
        assertTrue(vault.read(account, CredentialKind.REFRESH_TOKEN).isEmpty());
        assertEquals("other", vault.read(other, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
    }

    private UUID newAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.LINKEDIN, "external-" + id, "handle-" + id, null,
                AccountStatus.ACTIVE, NOW, NOW));
        return id;
    }
}
