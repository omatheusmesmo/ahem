package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;

/**
 * Registers and verifies passkeys, doing what the WebAuthn extension leaves to the application: single use of the
 * challenge, ownership and the counter. No route of a production build reaches it yet.
 */
@ApplicationScoped
public class PasskeyService {

    private static final Duration CHALLENGE_LIFETIME = Duration.ofMinutes(5);

    private final PasskeyCeremony ceremony;
    private final PasskeyRepository passkeys;
    private final Clock clock;

    public PasskeyService(PasskeyCeremony ceremony, PasskeyRepository passkeys, Clock clock) {
        this.ceremony = ceremony;
        this.passkeys = passkeys;
        this.clock = clock;
    }

    public String registrationOptions(String userName) {
        return record(ceremony.registrationOptions(userName), userName, PasskeyCeremonyType.REGISTRATION);
    }

    public String assertionOptions(String userName) {
        return record(ceremony.assertionOptions(userName), userName, PasskeyCeremonyType.ASSERTION);
    }

    public PasskeyCredential register(String userName, PasskeyRegistrationAnswer answer) {
        consume(answer.clientDataJson(), userName, PasskeyCeremonyType.REGISTRATION);
        PasskeyCredential credential = ceremony.verifyRegistration(userName, answer);
        if (!passkeys.save(credential)) {
            throw new DomainException("This passkey is already registered");
        }
        return credential;
    }

    public PasskeyCredential verify(String userName, PasskeyAssertionAnswer answer) {
        consume(answer.clientDataJson(), userName, PasskeyCeremonyType.ASSERTION);
        PasskeyCredential credential = ceremony.verifyAssertion(answer);
        if (!credential.userName().equals(userName)
                || !passkeys.advanceCounter(credential.credentialId(), credential.counter())) {
            throw new DomainException("The passkey answer was refused");
        }
        return credential;
    }

    private String record(PasskeyOptions options, String userName, PasskeyCeremonyType type) {
        if (!passkeys.recordChallenge(options.challenge(), userName, type,
                clock.instant().plus(CHALLENGE_LIFETIME))) {
            ceremony.discardChallenge();
            throw new DomainException("The passkey ceremony has to start again");
        }
        return options.json();
    }

    private void consume(String clientDataJson, String userName, PasskeyCeremonyType type) {
        if (!passkeys.consumeChallenge(ceremony.challengeOf(clientDataJson), userName, type, clock.instant())) {
            throw new DomainException("The passkey answer was refused");
        }
    }
}
