package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistration;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;

/**
 * The WebAuthn protocol of the current request. It verifies and returns data: it stores nothing and signs nobody
 * in. A refused answer is a {@code DomainException}.
 */
public interface PasskeyCeremony {

    /**
     * The options name the account, carry its id as the user handle and exclude the credentials it already has.
     */
    PasskeyOptions registrationOptions(UUID userId, String accountName, List<Passkey> registered);

    /** The options allow the given credentials and no other. */
    PasskeyOptions assertionOptions(UUID userId, List<Passkey> registered);

    /** Forgets the challenge the client holds, so that the next ceremony gets a new one. */
    void discardChallenge();

    /** The challenge an answer claims to sign. Nothing is verified yet. */
    String challengeOf(String clientDataJson);

    PasskeyRegistration verifyRegistration(UUID userId, PasskeyRegistrationAnswer answer);

    /** Returns the stored credential that signed, with the counter the authenticator presented. */
    PasskeyCredential verifyAssertion(PasskeyAssertionAnswer answer);
}
