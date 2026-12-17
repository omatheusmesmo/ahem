package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.vault.VaultRotation;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Keeps the credentials of the connected accounts encrypted at rest. It is the only way to store or
 * read a token.
 */
public interface CredentialVault {

    /**
     * Stores the credential, replacing the one of the same kind the account already has.
     *
     * @param expiresAt when the network stops accepting it, or null
     */
    void store(UUID accountId, CredentialKind kind, Secret secret, Instant expiresAt);

    Optional<Credential> read(UUID accountId, CredentialKind kind);

    /**
     * Deletes every credential of the account.
     */
    void delete(UUID accountId);

    /**
     * Encrypts again, with the active key, every credential stored under another key. Either all of
     * them are moved or none is.
     */
    VaultRotation rotate();
}
