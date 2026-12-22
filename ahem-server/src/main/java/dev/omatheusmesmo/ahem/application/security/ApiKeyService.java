package dev.omatheusmesmo.ahem.application.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.ApiKeyRepository;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Role;

@ApplicationScoped
public class ApiKeyService {

    static final String BOOTSTRAP_KEY_NAME = "bootstrap";
    private static final int BOOTSTRAP_SCAN_PAGE_SIZE = 100;
    private static final Duration USE_RESOLUTION = Duration.ofMinutes(1);

    private final ApiKeyRepository apiKeys;
    private final Clock clock;
    private final SecureRandom random;

    public ApiKeyService(ApiKeyRepository apiKeys, Clock clock) {
        this.apiKeys = apiKeys;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    @Transactional
    public CreatedApiKey create(String name, Set<Role> roles) {
        return create(name, roles, null);
    }

    @Transactional
    public CreatedApiKey create(String name, Set<Role> roles, Instant expiresAt) {
        Instant now = clock.instant();
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new DomainException("API key expiresAt must be in the future");
        }
        String secret = ApiKeySecret.generate(random);
        return new CreatedApiKey(apiKeys.save(newKey(name, roles, secret, expiresAt)), secret);
    }

    /**
     * The valid key that matches the secret, if any. A revoked, expired or unknown key look the same.
     */
    @Transactional
    public Optional<ApiKey> authenticate(String secret) {
        if (!ApiKeySecret.isWellFormed(secret)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<ApiKey> valid = apiKeys.findByKeyHash(ApiKeySecret.hash(secret))
                .filter(key -> key.isActive(now));
        valid.ifPresent(key -> apiKeys.recordUse(key.id(), now, now.minus(USE_RESOLUTION)));
        return valid;
    }

    @Transactional
    public List<ApiKey> list(PageRequest page) {
        return apiKeys.findAll(page);
    }

    /**
     * Revokes the key. Revoking a key that is already revoked changes nothing.
     *
     * @return false when there is no key with this id
     */
    @Transactional
    public boolean revoke(UUID id) {
        Optional<ApiKey> found = apiKeys.findById(id);
        found.filter(key -> !key.isRevoked()).ifPresent(key -> apiKeys.save(key.revoked(clock.instant())));
        return found.isPresent();
    }

    /**
     * Reports whether the bootstrap key is still active while other keys exist. Keys are read a page at a time.
     */
    @Transactional
    public boolean bootstrapKeyLingers() {
        BootstrapKeyPolicy policy = new BootstrapKeyPolicy(clock.instant());
        for (int page = 0;; page++) {
            List<ApiKey> batch = apiKeys.findAll(new PageRequest(page, BOOTSTRAP_SCAN_PAGE_SIZE));
            batch.forEach(policy::observe);
            if (batch.size() < BOOTSTRAP_SCAN_PAGE_SIZE) {
                return policy.lingers();
            }
        }
    }

    /**
     * Creates an admin key when none is active, which happens when a lock down revoked every key from the web UI.
     * Nothing else could create one again.
     */
    @Transactional
    public Optional<CreatedApiKey> createIfNoActiveAdmin(String name) {
        Instant now = clock.instant();
        for (int page = 0;; page++) {
            List<ApiKey> batch = apiKeys.findAll(new PageRequest(page, BOOTSTRAP_SCAN_PAGE_SIZE));
            if (batch.stream().anyMatch(key -> key.isActive(now) && key.grantedRoles().contains(Role.ADMIN))) {
                return Optional.empty();
            }
            if (batch.size() < BOOTSTRAP_SCAN_PAGE_SIZE) {
                return Optional.of(create(name, EnumSet.of(Role.ADMIN)));
            }
        }
    }

    /**
     * Registers the given secret as an admin key when the server has no API key at all.
     *
     * @return true when the key was registered
     * @throws IllegalArgumentException when the secret is too weak to be an API key
     */
    @Transactional
    public boolean registerBootstrapKey(String secret) {
        if (!ApiKeySecret.isWellFormed(secret)) {
            throw new IllegalArgumentException("The bootstrap API key must start with " + ApiKeySecret.MARKER
                    + " and have at least " + ApiKeySecret.MINIMUM_LENGTH + " printable characters without spaces");
        }
        if (!apiKeys.isEmpty()) {
            return false;
        }
        apiKeys.save(newKey(BOOTSTRAP_KEY_NAME, EnumSet.of(Role.ADMIN), secret, null));
        return true;
    }

    private ApiKey newKey(String name, Set<Role> roles, String secret, Instant expiresAt) {
        return new ApiKey(UUID.randomUUID(), name, ApiKeySecret.hash(secret), ApiKeySecret.prefix(secret), roles,
                clock.instant(), null, expiresAt, null);
    }
}
