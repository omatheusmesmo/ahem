package dev.omatheusmesmo.ahem.application.vault;

import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.CredentialKind;

/**
 * A stored credential failed authentication: it was modified, copied from another account or kind,
 * or the key of its version is not the one it was encrypted with.
 */
public class CredentialDecryptionException extends RuntimeException {

    public CredentialDecryptionException(UUID accountId, CredentialKind kind, int keyVersion, Throwable cause) {
        super("The " + kind + " credential of account " + accountId + " could not be decrypted with vault key version "
                + keyVersion + ": it was modified, moved from another account or encrypted with a different key",
                cause);
    }
}
