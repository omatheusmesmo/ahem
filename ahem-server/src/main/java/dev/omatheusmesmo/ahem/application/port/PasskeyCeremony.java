package dev.omatheusmesmo.ahem.application.port;

import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;

/**
 * The WebAuthn protocol of the current request. It verifies and returns data: it stores nothing and signs nobody
 * in. A refused answer is a {@code DomainException}.
 */
public interface PasskeyCeremony {

    PasskeyOptions registrationOptions(String userName);

    PasskeyOptions assertionOptions(String userName);

    /** Forgets the challenge the client holds, so that the next ceremony gets a new one. */
    void discardChallenge();

    /** The challenge an answer claims to sign. Nothing is verified yet. */
    String challengeOf(String clientDataJson);

    PasskeyCredential verifyRegistration(String userName, PasskeyRegistrationAnswer answer);

    /** Returns the stored credential that signed, with the counter the authenticator presented. */
    PasskeyCredential verifyAssertion(PasskeyAssertionAnswer answer);
}
