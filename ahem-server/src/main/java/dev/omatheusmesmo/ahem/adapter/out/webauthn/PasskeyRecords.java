package dev.omatheusmesmo.ahem.adapter.out.webauthn;

import java.util.Base64;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import io.quarkus.security.webauthn.WebAuthnCredentialRecord;
import io.quarkus.security.webauthn.WebAuthnCredentialRecord.RequiredPersistedData;

/** Between the credential record of the extension and ours. */
final class PasskeyRecords {

    private PasskeyRecords() {
    }

    static PasskeyCredential toDomain(WebAuthnCredentialRecord credential) {
        RequiredPersistedData data = credential.getRequiredPersistedData();
        return new PasskeyCredential(data.credentialId(), UUID.fromString(data.username()),
                data.aaguid(),
                Base64.getEncoder().encodeToString(data.publicKey()), data.publicKeyAlgorithm(), data.counter());
    }

    static WebAuthnCredentialRecord toExtension(PasskeyCredential credential) {
        return WebAuthnCredentialRecord.fromRequiredPersistedData(new RequiredPersistedData(credential.userId().toString(),
                credential.credentialId(), credential.aaguid(), Base64.getDecoder().decode(credential.publicKey()),
                credential.algorithm(), credential.counter()));
    }
}
