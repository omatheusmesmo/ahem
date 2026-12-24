package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.Argon2idPasswordHasher;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class SecondFactorFailuresTest {

    private static final String ADDRESS = "203.0.113.9";
    private static final String WRONG_RECOVERY_CODE = "ABCD-EFGH-JKMN";
    private static final int MAX_ATTEMPTS = 5;

    @Inject
    AppUserService service;

    @Inject
    AppUserRepository users;

    @InjectSpy
    Argon2idPasswordHasher hasher;

    @Test
    void aWrongSixDigitCodeCountsWithoutHashingAnyRecoveryCode() {
        TestUser user = TestUsers.create("approver");
        clearInvocations(hasher);

        assertFalse(signIn(user, wrongCode(user)));

        verify(hasher, never()).verify(any(), any());
        assertEquals(1, stored(user).failedAttempts());
    }

    @Test
    void malformedValuesCountWithoutHashing() {
        TestUser user = TestUsers.create("approver");
        clearInvocations(hasher);

        for (String malformed : List.of("", "12345", "1234567", "ABCD-EFGH-IJKL")) {
            assertFalse(signIn(user, malformed));
        }

        verify(hasher, never()).verify(any(), any());
        assertEquals(4, stored(user).failedAttempts());
    }

    @Test
    void aWrongValueShapedLikeARecoveryCodeIsCheckedAndCounts() {
        TestUser user = TestUsers.create("approver");
        clearInvocations(hasher);

        assertFalse(signIn(user, WRONG_RECOVERY_CODE));

        verify(hasher, atLeastOnce()).verify(any(), any());
        assertEquals(1, stored(user).failedAttempts());
    }

    @Test
    void aCodeThatCannotBeCheckedCountsAndIsNotConsumed() {
        TestUser user = TestUsers.create("approver");
        String recoveryCode = user.recoveryCodes().remove();
        doThrow(new PasswordHashBusyException()).when(hasher).verify(any(), any());

        assertFalse(signIn(user, recoveryCode));

        assertEquals(1, stored(user).failedAttempts());
        reset(hasher);
        assertTrue(signIn(user, recoveryCode));
    }

    @Test
    void aBusyHasherDoesNotKeepTheAccountOpenForGuessing() {
        TestUser user = TestUsers.create("approver");
        doThrow(new PasswordHashBusyException()).when(hasher).verify(any(), any());

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            assertFalse(signIn(user, WRONG_RECOVERY_CODE));
        }

        assertTrue(stored(user).isLocked(Instant.now()));
    }

    @Test
    void aBusyHasherCountsAtWebStepUpToo() {
        TestUser user = TestUsers.create("approver");
        doThrow(new PasswordHashBusyException()).when(hasher).verify(any(), any());

        boolean verified = Rows.across(() -> service.verifyWebStepUpCode(user.id(), WRONG_RECOVERY_CODE,
                user.username(), ADDRESS));

        assertFalse(verified);
        assertEquals(1, stored(user).failedAttempts());
    }

    @Test
    void parallelWrongCodesEachCount()
            throws InterruptedException, ExecutionException, TimeoutException {
        TestUser user = TestUsers.create("approver");
        String wrong = wrongCode(user);
        int parallel = MAX_ATTEMPTS - 1;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> attempts = new ArrayList<>();
        ExecutorService threads = Executors.newFixedThreadPool(parallel);
        try {
            for (int attempt = 0; attempt < parallel; attempt++) {
                attempts.add(threads.submit(() -> {
                    start.await();
                    return signIn(user, wrong);
                }));
            }
            start.countDown();
            for (Future<Boolean> attempt : attempts) {
                assertFalse(attempt.get(30, TimeUnit.SECONDS));
            }
        } finally {
            threads.shutdownNow();
        }

        assertEquals(parallel, stored(user).failedAttempts());
        assertFalse(signIn(user, wrong));
        assertTrue(stored(user).isLocked(Instant.now()));
    }

    private boolean signIn(TestUser user, String code) {
        return service.verifySecondFactor(user.id(), code, ADDRESS, Optional.empty()).isPresent();
    }

    private AppUser stored(TestUser user) {
        return Rows.across(() -> QuarkusTransaction.requiringNew()
                .call(() -> users.findById(user.id()).orElseThrow()));
    }

    private static String wrongCode(TestUser user) {
        return TotpCodec.generateCodeForStep(user.secret(), TotpCodec.timeStep(Instant.now()) - 1000L,
                TotpCodec.DIGITS);
    }
}
