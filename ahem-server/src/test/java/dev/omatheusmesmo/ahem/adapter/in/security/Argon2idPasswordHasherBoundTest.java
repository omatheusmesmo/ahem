package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;

class Argon2idPasswordHasherBoundTest {

    private static final int CALLERS = 8;

    @Test
    void hashingANewPasswordIsRefusedWhileTheHasherIsFull() throws InterruptedException, TimeoutException {
        Argon2idPasswordHasher hasher = new Argon2idPasswordHasher(1);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> hashes = new ArrayList<>();
        ExecutorService threads = Executors.newFixedThreadPool(CALLERS);
        int hashed = 0;
        int refused = 0;
        try {
            for (int caller = 0; caller < CALLERS; caller++) {
                hashes.add(threads.submit(() -> {
                    start.await();
                    return hasher.hash("a-long-test-only-passphrase".toCharArray());
                }));
            }
            start.countDown();
            for (Future<String> hash : hashes) {
                try {
                    hash.get(30, TimeUnit.SECONDS);
                    hashed++;
                } catch (ExecutionException failure) {
                    assertTrue(failure.getCause() instanceof PasswordHashBusyException, failure.toString());
                    refused++;
                }
            }
        } finally {
            threads.shutdownNow();
        }

        assertTrue(hashed >= 1, "one caller gets the slot");
        assertTrue(refused >= 1, "the callers past the bound are refused");
        assertTrue(hasher.isValidPhcHash(hasher.hash("another-test-only-passphrase".toCharArray())),
                "the slot is free again");
    }
}
