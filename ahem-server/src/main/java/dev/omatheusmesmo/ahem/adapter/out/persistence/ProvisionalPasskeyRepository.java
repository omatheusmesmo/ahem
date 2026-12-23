package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PasskeyRepository;
import dev.omatheusmesmo.ahem.domain.PasskeyCeremonyType;
import dev.omatheusmesmo.ahem.domain.PasskeyCredential;

/**
 * Provisional, in memory and size bounded store for the native gate (#324). It forgets everything at a restart and
 * drops the oldest entry when full. The tables of #325 replace it before any user can register a passkey.
 */
@ApplicationScoped
public class ProvisionalPasskeyRepository implements PasskeyRepository {

    private static final int MAX_ENTRIES = 100;

    private final Map<String, Challenge> challenges = bounded();
    private final Map<String, PasskeyCredential> credentials = bounded();

    @Override
    public synchronized boolean recordChallenge(String challenge, String userName, PasskeyCeremonyType type,
            Instant expiresAt) {
        Challenge known = challenges.get(challenge);
        if (known != null && !known.isUnusedFor(userName, type)) {
            return false;
        }
        challenges.put(challenge, new Challenge(userName, type, expiresAt, false));
        return true;
    }

    @Override
    public synchronized boolean consumeChallenge(String challenge, String userName, PasskeyCeremonyType type,
            Instant now) {
        Challenge known = challenges.get(challenge);
        if (known == null || !known.isUnusedFor(userName, type) || !now.isBefore(known.expiresAt())) {
            return false;
        }
        challenges.put(challenge, new Challenge(userName, type, known.expiresAt(), true));
        return true;
    }

    @Override
    public synchronized boolean save(PasskeyCredential credential) {
        return credentials.putIfAbsent(credential.credentialId(), credential) == null;
    }

    @Override
    public synchronized Optional<PasskeyCredential> findByCredentialId(String credentialId) {
        return Optional.ofNullable(credentials.get(credentialId));
    }

    @Override
    public synchronized List<PasskeyCredential> findByUserName(String userName) {
        return credentials.values().stream()
                .filter(credential -> credential.userName().equals(userName))
                .toList();
    }

    @Override
    public synchronized boolean advanceCounter(String credentialId, long counter) {
        PasskeyCredential stored = credentials.get(credentialId);
        if (stored == null || counter <= stored.counter() && (counter != 0 || stored.counter() != 0)) {
            return false;
        }
        credentials.put(credentialId, new PasskeyCredential(stored.credentialId(), stored.userName(),
                stored.aaguid(), stored.publicKey(), stored.algorithm(), counter));
        return true;
    }

    private static <V> Map<String, V> bounded() {
        return new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MAX_ENTRIES;
            }
        };
    }

    private record Challenge(String userName, PasskeyCeremonyType type, Instant expiresAt, boolean used) {

        private boolean isUnusedFor(String expectedUser, PasskeyCeremonyType expectedType) {
            return !used && userName.equals(expectedUser) && type == expectedType;
        }
    }
}
