package dev.omatheusmesmo.ahem.adapter.in.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.password.Argon2idPhc;

/**
 * Server adapter of the {@link PasswordHasher} port. The hashing itself lives in the shared
 * {@code ahem-core} module (also used by the CLI); this class bounds how many hashes, for new passwords and for
 * verifications alike, run or wait at once.
 */
@ApplicationScoped
public class Argon2idPasswordHasher implements PasswordHasher {

    public static final int DEFAULT_ANONYMOUS_HASH_WAITERS = 4;
    private static final int MAX_CONCURRENT_HASHES = 2;

    private final Argon2idPhc phc = new Argon2idPhc(new SecureRandom());
    private final Semaphore permits = new Semaphore(MAX_CONCURRENT_HASHES);
    private final Semaphore admitted;

    public Argon2idPasswordHasher() {
        this(DEFAULT_ANONYMOUS_HASH_WAITERS);
    }

    @Inject
    public Argon2idPasswordHasher(WebSecurityConfig config) {
        this(config.rateLimit().anonymousHashWaiters());
    }

    Argon2idPasswordHasher(int maxAdmitted) {
        this.admitted = new Semaphore(Math.max(1, maxAdmitted));
    }

    public String hash(char[] password) {
        return bounded(() -> phc.hash(password));
    }

    public String hash(char[] password, int memoryKb, int iterations, int parallelism) {
        return bounded(() -> phc.hash(password, memoryKb, iterations, parallelism));
    }

    public boolean isValidPhcHash(String encoded) {
        return phc.isValid(encoded);
    }

    public boolean verify(char[] password, String encoded) {
        if (password == null) {
            return false;
        }
        Optional<Argon2idPhc.Parsed> parsedOptional = phc.parse(encoded);
        if (parsedOptional.isEmpty()) {
            return false;
        }
        Argon2idPhc.Parsed parsed = parsedOptional.get();
        try {
            return bounded(() -> matches(password, parsed));
        } finally {
            parsed.clear();
        }
    }

    private boolean matches(char[] password, Argon2idPhc.Parsed parsed) {
        byte[] actual = phc.derive(password, parsed);
        try {
            return MessageDigest.isEqual(parsed.hash(), actual);
        } finally {
            Arrays.fill(actual, (byte) 0);
        }
    }

    private <T> T bounded(Supplier<T> work) {
        if (!admitted.tryAcquire()) {
            throw new PasswordHashBusyException();
        }
        boolean acquired = false;
        try {
            permits.acquire();
            acquired = true;
            return work.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new PasswordHashBusyException();
        } finally {
            if (acquired) {
                permits.release();
            }
            admitted.release();
        }
    }
}
