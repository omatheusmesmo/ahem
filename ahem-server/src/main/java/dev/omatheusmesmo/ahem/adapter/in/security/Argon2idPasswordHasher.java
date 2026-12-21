package dev.omatheusmesmo.ahem.adapter.in.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.Semaphore;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.password.Argon2idPhc;

/**
 * Server adapter of the {@link PasswordHasher} port. The hashing itself lives in the shared
 * {@code ahem-password} module (also used by the CLI); this class bounds how many verifications run at once.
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
        return phc.hash(password);
    }

    public String hash(char[] password, int memoryKb, int iterations, int parallelism) {
        return phc.hash(password, memoryKb, iterations, parallelism);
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
        if (!admitted.tryAcquire()) {
            Arrays.fill(parsed.salt(), (byte) 0);
            Arrays.fill(parsed.hash(), (byte) 0);
            throw new PasswordHashBusyException();
        }
        boolean acquired = false;
        byte[] actual = null;
        try {
            permits.acquire();
            acquired = true;
            actual = phc.derive(password, parsed);
            return MessageDigest.isEqual(parsed.hash(), actual);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (actual != null) {
                Arrays.fill(actual, (byte) 0);
            }
            parsed.clear();
            if (acquired) {
                permits.release();
            }
            admitted.release();
        }
    }
}
