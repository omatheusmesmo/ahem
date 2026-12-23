package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.PasskeyCeremony;
import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.port.RetentionRepository;
import dev.omatheusmesmo.ahem.application.port.UserPurgeRepository;
import dev.omatheusmesmo.ahem.application.retention.RetentionRule;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;
import dev.omatheusmesmo.ahem.domain.PasskeyOptions;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistration;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/** The ceremony is faked so that only what Ahem stores decides. The protocol is covered by PasskeyProbeTest. */
@QuarkusTest
class PasskeyServiceTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final PasskeyService.Requester REQUESTER = new PasskeyService.Requester("alice", "web",
            "192.0.2.1");

    @Inject
    PasskeyRepository passkeys;

    @Inject
    RetentionRepository retention;

    @Inject
    UserPurgeRepository purge;

    @Inject
    EntityManager entityManager;

    @Inject
    AppUserRepository accounts;

    @Inject
    AuditService audit;

    @Inject
    RecoveryCodeRepository recoveryCodes;

    private final FakeCeremony ceremony = new FakeCeremony();
    private UUID alice;
    private UUID mallory;
    private PasskeyService service;

    @BeforeEach
    void users() {
        alice = TestUsers.create("approver").id();
        mallory = TestUsers.create("approver").id();
        service = service(Optional.of("https://ahem.example.com"));
    }

    @Test
    void refusesACounterThatWasAlreadyPresentedBecauseItWasPersisted() {
        PasskeyCredential credential = store(alice);
        ceremony.signs(credential, 2);
        service.assertionOptions(alice);
        service.verify(alice, assertion(ceremony.issued));

        assertEquals(2, passkeys.findByUserId(alice).getFirst().credential().counter());
        service.assertionOptions(alice);
        PasskeyAssertionAnswer replayed = assertion(ceremony.issued);
        assertThrows(DomainException.class, () -> service.verify(alice, replayed));
    }

    @Test
    void keepsWhatDescribesAPasskey() {
        PasskeyCredential credential = new PasskeyCredential("credential-" + UUID.randomUUID(), alice,
                UUID.randomUUID(), "key", -7, 0);
        ceremony.signs(credential, 0);
        service.registrationOptions(alice);
        service.register(alice, "  Phone  ", new PasskeyRegistrationAnswer("id", "id", "public-key",
                ceremony.issued, "object", List.of("hybrid", "internal", "made-up")), REQUESTER);

        Passkey stored = passkeys.findByUserId(alice).getFirst();

        assertEquals("Phone", stored.label());
        assertEquals("ahem.example.com", stored.relyingPartyId());
        assertEquals(Set.of(PasskeyTransport.HYBRID, PasskeyTransport.INTERNAL), stored.transports());
        assertEquals(NOW, stored.createdAt());
        assertNull(stored.lastUsedAt());
    }

    @Test
    void recordsWhenAPasskeyWasLastUsedOnlyForAnAcceptedAssertion() {
        PasskeyCredential credential = store(alice);
        ceremony.signs(credential, 1);
        service.assertionOptions(alice);
        PasskeyAssertionAnswer stale = assertion(ceremony.issued);

        assertThrows(DomainException.class, () -> service.verify(alice, stale));
        assertNull(passkeys.findByUserId(alice).getFirst().lastUsedAt());

        ceremony.signs(credential, 2);
        service.assertionOptions(alice);
        service.verify(alice, assertion(ceremony.issued));

        assertEquals(NOW, passkeys.findByUserId(alice).getFirst().lastUsedAt());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   ", "two\nlines",
            "a name that goes on and on until it is longer than sixty four characters" })
    void refusesANameThatCannotBeShown(String label) {
        assertThrows(DomainException.class, () -> service.register(alice, label, null, REQUESTER));
    }

    @Test
    void usesAChallengeOnce() {
        PasskeyCredential credential = store(alice);
        service.assertionOptions(alice);
        String challenge = ceremony.issued;
        ceremony.signs(credential, 2);
        service.verify(alice, assertion(challenge));
        ceremony.signs(credential, 3);

        assertThrows(DomainException.class, () -> service.verify(alice, assertion(challenge)));
        assertFalse(passkeys.recordChallenge(challenge, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60)));
    }

    @Test
    void givesAChallengeToOneOfTheConcurrentAnswers() {
        String challenge = challenge();
        passkeys.recordChallenge(challenge, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60));

        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            List<CompletableFuture<Boolean>> answers = IntStream.range(0, 8)
                    .mapToObj(answer -> CompletableFuture.supplyAsync(() -> passkeys.consumeChallenge(challenge,
                            alice, PasskeyCeremonyType.ASSERTION, NOW), executor))
                    .toList();

            assertEquals(1, answers.stream().map(CompletableFuture::join).filter(Boolean::booleanValue).count());
        }
    }

    @Test
    void refusesAnExpiredChallengeAndTheWrongKindOfCeremony() {
        String challenge = challenge();
        passkeys.recordChallenge(challenge, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60));

        assertFalse(passkeys.consumeChallenge(challenge, alice, PasskeyCeremonyType.REGISTRATION, NOW));
        assertFalse(passkeys.consumeChallenge(challenge, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60)));
    }

    @Test
    void keepsAChallengeAsItsHash() {
        String challenge = challenge();
        passkeys.recordChallenge(challenge, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60));

        String stored = QuarkusTransaction.requiringNew().call(() -> (String) entityManager
                .createNativeQuery("select challenge_hash from passkey_ceremony where user_id = :user")
                .setParameter("user", alice)
                .getSingleResult());

        assertEquals(64, stored.length());
        assertFalse(stored.contains(challenge));
    }

    @Test
    void refusesTheCredentialOfAnotherUserAndLeavesItsCounter() {
        PasskeyCredential credential = store(alice);
        store(mallory);
        ceremony.signs(credential, 2);
        service.assertionOptions(mallory);
        PasskeyAssertionAnswer answer = assertion(ceremony.issued);

        assertThrows(DomainException.class, () -> service.verify(mallory, answer));
        assertFalse(passkeys.recordUse(mallory, credential.credentialId(), 5, NOW));
        assertEquals(1, passkeys.findByUserId(alice).getFirst().credential().counter());
        assertEquals(1, passkeys.findByUserId(mallory).size());
    }

    @Test
    void refusesAChallengeIssuedToAnotherUser() {
        PasskeyCredential credential = store(alice);
        store(mallory);
        ceremony.signs(credential, 2);
        service.assertionOptions(mallory);
        PasskeyAssertionAnswer answer = assertion(ceremony.issued);

        assertThrows(DomainException.class, () -> service.verify(alice, answer));
        assertFalse(passkeys.recordChallenge(ceremony.issued, alice, PasskeyCeremonyType.ASSERTION,
                NOW.plusSeconds(60)));
    }

    @Test
    void refusesAUserHandleThatNamesSomebodyElseAndLeavesTheCounter() {
        PasskeyCredential credential = store(alice);
        ceremony.signs(credential, 2);
        for (String foreign : List.of(handle(mallory), "AAAA", "not base64!")) {
            service.assertionOptions(alice);
            PasskeyAssertionAnswer answer = assertion(ceremony.issued, foreign);

            assertThrows(DomainException.class, () -> service.verify(alice, answer), foreign);
        }
        assertEquals(1, passkeys.findByUserId(alice).getFirst().credential().counter());

        service.assertionOptions(alice);
        service.verify(alice, assertion(ceremony.issued, handle(alice)));
    }

    @Test
    void offersOnlyThePasskeysOfTheConfiguredHost() {
        store(alice);
        PasskeyService moved = service(Optional.of("https://other.example.com"));

        assertTrue(service.isAvailableTo(alice));
        assertFalse(service.isAvailableTo(mallory));
        assertFalse(moved.isAvailableTo(alice));
        assertFalse(service(Optional.empty()).isAvailableTo(alice));
        assertThrows(DomainException.class, () -> moved.assertionOptions(alice));
        assertThrows(DomainException.class, () -> service.assertionOptions(mallory));
        service.assertionOptions(alice);
        assertEquals(passkeys.findByUserId(alice), ceremony.allowed);
    }

    @Test
    void doesNotHandACredentialIdOverToASecondUser() {
        PasskeyCredential credential = store(alice);

        assertFalse(passkeys.save(passkey(new PasskeyCredential(credential.credentialId(), mallory,
                credential.aaguid(), "other", -7, 0))));
        assertEquals(alice, passkeys.findByCredentialIdAcrossOwners(credential.credentialId())
                .orElseThrow()
                .credential()
                .userId());
    }

    @Test
    void registersNoMoreThanTheLimit() {
        IntStream.range(0, PasskeyRepository.MAX_PER_USER).forEach(index -> store(alice));
        ceremony.signs(new PasskeyCredential("one-more-" + UUID.randomUUID(), alice, UUID.randomUUID(), "key", -7, 0),
                0);
        String challenge = challenge();
        passkeys.recordChallenge(challenge, alice, PasskeyCeremonyType.REGISTRATION, NOW.plusSeconds(60));
        PasskeyRegistrationAnswer answer = new PasskeyRegistrationAnswer("id", "id", "public-key", challenge,
                "object", null);

        assertThrows(DomainException.class, () -> service.registrationOptions(alice));
        assertThrows(DomainException.class, () -> service.register(alice, "One more", answer, REQUESTER));
        assertEquals(PasskeyRepository.MAX_PER_USER, passkeys.findByUserId(alice).size());
    }

    @Test
    void removesOnlyAPasskeyOfTheUserAndEndsTheirOtherSessions() {
        store(alice);
        UUID id = passkeys.findByUserId(alice).getFirst().id();
        int version = accounts.findById(alice).orElseThrow().sessionVersion();

        assertThrows(ResourceNotFoundException.class, () -> service.remove(mallory, id, REQUESTER));
        assertEquals(1, passkeys.findByUserId(alice).size());
        assertEquals(version + 1, service(Optional.empty()).remove(alice, id, REQUESTER));
        assertTrue(passkeys.findByUserId(alice).isEmpty());
    }

    @Test
    void runsNoCeremonyWithoutAnOrigin() {
        PasskeyService off = service(Optional.empty());

        assertThrows(DomainException.class, () -> off.registrationOptions(alice));
        assertThrows(DomainException.class, () -> off.assertionOptions(alice));
        assertThrows(DomainException.class, () -> off.register(alice, "name", null, REQUESTER));
        assertThrows(DomainException.class, () -> off.verify(alice, null));
    }

    @Test
    void retentionRemovesOnlyExpiredCeremonies() {
        String expired = challenge();
        String live = challenge();
        passkeys.recordChallenge(expired, alice, PasskeyCeremonyType.ASSERTION, NOW.minus(Duration.ofDays(400)));
        passkeys.recordChallenge(live, alice, PasskeyCeremonyType.ASSERTION, NOW.plusSeconds(60));

        retention.delete(RetentionRule.PASSKEY_CEREMONIES, NOW.minus(Duration.ofDays(1)), NOW, 500);

        assertEquals(1, ceremoniesOf(alice));
        assertTrue(passkeys.consumeChallenge(live, alice, PasskeyCeremonyType.ASSERTION, NOW));
    }

    @Test
    void deletingAUserRemovesTheirPasskeysAndCeremonies() {
        PasskeyCredential credential = store(alice);
        PasskeyCredential other = store(mallory);
        service.assertionOptions(alice);
        QuarkusTransaction.requiringNew().run(() -> entityManager
                .createNativeQuery("update app_user set status = 'DELETING', disabled_at = now() where id = :user")
                .setParameter("user", alice)
                .executeUpdate());

        assertTrue(purge.purge(alice));

        assertTrue(passkeys.findByCredentialIdAcrossOwners(credential.credentialId()).isEmpty());
        assertEquals(0, ceremoniesOf(alice));
        assertTrue(passkeys.findByCredentialIdAcrossOwners(other.credentialId()).isPresent());
    }

    @Test
    void refusesPasskeyOnlyWithoutARecoveryCode() {
        store(alice);
        QuarkusTransaction.requiringNew().run(() -> recoveryCodes.deleteByUserId(alice));

        assertThrows(DomainException.class, () -> service.enablePasskeyOnly(alice, REQUESTER));
        assertFalse(service.isPasskeyOnly(alice));
    }

    @Test
    void whilePasskeyOnlyIsOnOnlyAPasskeyThatNoLongerWorksMayBeTheLastToGo() {
        store(alice);
        UUID id = passkeys.findByUserId(alice).getFirst().id();
        service.enablePasskeyOnly(alice, REQUESTER);

        assertThrows(DomainException.class, () -> service.remove(alice, id, REQUESTER));
        assertEquals(1, passkeys.findByUserId(alice).size());
        service(Optional.of("https://other.example.com")).remove(alice, id, REQUESTER);

        assertTrue(passkeys.findByUserId(alice).isEmpty());
        assertTrue(service.isPasskeyOnly(alice));
    }

    private PasskeyService service(Optional<String> origin) {
        return new PasskeyService(ceremony, passkeys, Clock.fixed(NOW, ZoneOffset.UTC),
                new PasskeyOrigin(() -> origin, ConfigProvider.getConfig()), accounts, audit, recoveryCodes);
    }

    private PasskeyCredential store(UUID owner) {
        PasskeyCredential credential = new PasskeyCredential("credential-" + UUID.randomUUID(), owner,
                UUID.randomUUID(), "key", -7, 1);
        assertTrue(passkeys.save(passkey(credential)));
        return credential;
    }

    private static Passkey passkey(PasskeyCredential credential) {
        return new Passkey(UUID.randomUUID(), credential, "Laptop", "ahem.example.com", Set.of(), NOW, null);
    }

    private long ceremoniesOf(UUID user) {
        return QuarkusTransaction.requiringNew().call(() -> ((Number) entityManager
                .createNativeQuery("select count(*) from passkey_ceremony where user_id = :user")
                .setParameter("user", user)
                .getSingleResult()).longValue());
    }

    private static String challenge() {
        return "challenge-" + UUID.randomUUID();
    }

    private static PasskeyAssertionAnswer assertion(String clientDataJson) {
        return assertion(clientDataJson, null);
    }

    private static PasskeyAssertionAnswer assertion(String clientDataJson, String userHandle) {
        return new PasskeyAssertionAnswer("credential", "credential", "public-key", clientDataJson, "data",
                "signature", userHandle);
    }

    private static String handle(UUID user) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Passkey.userHandle(user));
    }

    private static final class FakeCeremony implements PasskeyCeremony {

        private String issued;
        private PasskeyCredential signed;
        private List<Passkey> allowed;

        void signs(PasskeyCredential credential, long counter) {
            signed = new PasskeyCredential(credential.credentialId(), credential.userId(), credential.aaguid(),
                    credential.publicKey(), credential.algorithm(), counter);
        }

        @Override
        public PasskeyOptions registrationOptions(UUID userId, String accountName, List<Passkey> registered) {
            return issue();
        }

        @Override
        public PasskeyOptions assertionOptions(UUID userId, List<Passkey> registered) {
            allowed = registered;
            return issue();
        }

        @Override
        public void discardChallenge() {
        }

        @Override
        public String challengeOf(String clientDataJson) {
            return clientDataJson;
        }

        @Override
        public PasskeyRegistration verifyRegistration(UUID userId, PasskeyRegistrationAnswer answer) {
            return new PasskeyRegistration(signed, "ahem.example.com");
        }

        @Override
        public PasskeyCredential verifyAssertion(PasskeyAssertionAnswer answer) {
            return signed;
        }

        private PasskeyOptions issue() {
            issued = challenge();
            return new PasskeyOptions("{}", issued);
        }
    }
}
