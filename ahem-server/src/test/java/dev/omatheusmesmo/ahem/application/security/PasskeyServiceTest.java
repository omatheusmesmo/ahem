package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.persistence.ProvisionalPasskeyRepository;
import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;

class PasskeyServiceTest {

    private static final PasskeyCredential OWNED_BY_ALICE = new PasskeyCredential("credential", "alice",
            UUID.randomUUID(), "key", -7, 1);

    private final ProvisionalPasskeyRepository passkeys = new ProvisionalPasskeyRepository();
    private final PasskeyService service = new PasskeyService(new AlwaysVerifies(), passkeys,
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    void refusesTheCredentialOfAnotherUserAndLeavesItsCounter() {
        passkeys.save(OWNED_BY_ALICE);
        service.assertionOptions("mallory");

        assertThrows(DomainException.class, () -> service.verify("mallory", assertion()));
        assertEquals(1, passkeys.findByCredentialId("credential").orElseThrow().counter());
    }

    @Test
    void refusesAChallengeIssuedToAnotherUser() {
        passkeys.save(OWNED_BY_ALICE);
        service.assertionOptions("mallory");

        assertThrows(DomainException.class, () -> service.verify("alice", assertion()));
    }

    private static PasskeyAssertionAnswer assertion() {
        return new PasskeyAssertionAnswer("credential", "credential", "public-key", "challenge", "data",
                "signature", null);
    }

    private static final class AlwaysVerifies implements PasskeyCeremony {

        @Override
        public PasskeyOptions registrationOptions(String userName) {
            return new PasskeyOptions("{}", "challenge");
        }

        @Override
        public PasskeyOptions assertionOptions(String userName) {
            return new PasskeyOptions("{}", "challenge");
        }

        @Override
        public void discardChallenge() {
        }

        @Override
        public String challengeOf(String clientDataJson) {
            return clientDataJson;
        }

        @Override
        public PasskeyCredential verifyRegistration(String userName, PasskeyRegistrationAnswer answer) {
            return OWNED_BY_ALICE;
        }

        @Override
        public PasskeyCredential verifyAssertion(PasskeyAssertionAnswer answer) {
            return new PasskeyCredential("credential", "alice", OWNED_BY_ALICE.aaguid(), "key", -7, 2);
        }
    }
}
