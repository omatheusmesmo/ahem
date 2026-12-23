package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistration;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;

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
    private final PasskeyOrigin origin;

    public PasskeyService(PasskeyCeremony ceremony, PasskeyRepository passkeys, Clock clock, PasskeyOrigin origin) {
        this.ceremony = ceremony;
        this.passkeys = passkeys;
        this.clock = clock;
        this.origin = origin;
    }

    public String registrationOptions(UUID userId) {
        origin.require();
        return record(ceremony.registrationOptions(userId), userId, PasskeyCeremonyType.REGISTRATION);
    }

    public String assertionOptions(UUID userId) {
        origin.require();
        return record(ceremony.assertionOptions(userId), userId, PasskeyCeremonyType.ASSERTION);
    }

    public Passkey register(UUID userId, String label, PasskeyRegistrationAnswer answer) {
        origin.require();
        String name = Passkey.checkedLabel(label);
        consume(answer.clientDataJson(), userId, PasskeyCeremonyType.REGISTRATION);
        PasskeyRegistration registration = ceremony.verifyRegistration(userId, answer);
        if (passkeys.findByUserId(userId).size() >= PasskeyRepository.MAX_PER_USER) {
            throw new DomainException(
                    "No more than " + PasskeyRepository.MAX_PER_USER + " passkeys can be registered");
        }
        Passkey passkey = new Passkey(registration.credential(), name, registration.relyingPartyId(),
                transports(answer), clock.instant(), null);
        if (!passkeys.save(passkey)) {
            throw new DomainException("This passkey is already registered");
        }
        return passkey;
    }

    public PasskeyCredential verify(UUID userId, PasskeyAssertionAnswer answer) {
        origin.require();
        consume(answer.clientDataJson(), userId, PasskeyCeremonyType.ASSERTION);
        PasskeyCredential credential = ceremony.verifyAssertion(answer);
        if (!credential.userId().equals(userId)
                || !passkeys.recordUse(userId, credential.credentialId(), credential.counter(), clock.instant())) {
            throw new DomainException("The passkey answer was refused");
        }
        return credential;
    }

    private static Set<PasskeyTransport> transports(PasskeyRegistrationAnswer answer) {
        return answer.transports()
                .stream()
                .flatMap(name -> PasskeyTransport.fromWireName(name).stream())
                .collect(Collectors.toSet());
    }

    private String record(PasskeyOptions options, UUID userId, PasskeyCeremonyType type) {
        if (!passkeys.recordChallenge(options.challenge(), userId, type,
                clock.instant().plus(CHALLENGE_LIFETIME))) {
            ceremony.discardChallenge();
            throw new DomainException("The passkey ceremony has to start again");
        }
        return options.json();
    }

    private void consume(String clientDataJson, UUID userId, PasskeyCeremonyType type) {
        if (!passkeys.consumeChallenge(ceremony.challengeOf(clientDataJson), userId, type, clock.instant())) {
            throw new DomainException("The passkey answer was refused");
        }
    }
}
