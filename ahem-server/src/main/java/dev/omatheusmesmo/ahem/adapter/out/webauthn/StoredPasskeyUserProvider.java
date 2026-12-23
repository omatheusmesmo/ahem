package dev.omatheusmesmo.ahem.adapter.out.webauthn;

import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import io.quarkus.security.webauthn.WebAuthnCredentialRecord;
import io.quarkus.security.webauthn.WebAuthnUserProvider;
import io.smallrye.mutiny.Uni;

/**
 * The read only view of the stored credentials the extension asks for. It keeps the defaults for writes, which only
 * the disabled endpoints of the extension use, and for roles: a passkey cookie of the extension grants none.
 */
@ApplicationScoped
public class StoredPasskeyUserProvider implements WebAuthnUserProvider {

    private final PasskeyRepository passkeys;

    public StoredPasskeyUserProvider(PasskeyRepository passkeys) {
        this.passkeys = passkeys;
    }

    @Override
    public Uni<List<WebAuthnCredentialRecord>> findByUsername(String userName) {
        return Uni.createFrom().item(() -> passkeys.findByUserId(UUID.fromString(userName)).stream()
                .map(passkey -> PasskeyRecords.toExtension(passkey.credential()))
                .toList());
    }

    @Override
    public Uni<WebAuthnCredentialRecord> findByCredentialId(String credentialId) {
        return Uni.createFrom().item(() -> passkeys.findByCredentialIdAcrossOwners(credentialId)
                .map(passkey -> PasskeyRecords.toExtension(passkey.credential()))
                .orElseThrow(() -> new DomainException("The passkey answer was refused")));
    }
}
