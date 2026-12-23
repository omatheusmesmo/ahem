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
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.AppUser;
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

    private final AppUserRepository users;

    private final LockdownService lockdown;

    public ApiKeyService(ApiKeyRepository apiKeys, AppUserRepository users, LockdownService lockdown, Clock clock) {
        this.lockdown = lockdown;
        this.users = users;
        this.apiKeys = apiKeys;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    @Transactional
    public CreatedApiKey create(UUID ownerUserId, String name, Set<Role> roles) {
        return create(ownerUserId, name, roles, null);
    }

    /**
     * Creates a key for the user. A lock down refuses it, like any other new authorization.
     *
     * @throws LockdownActiveException while locked down
     */
    @Transactional
    public CreatedApiKey create(UUID ownerUserId, String name, Set<Role> roles, Instant expiresAt) {
        Instant now = clock.instant();
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new DomainException("API key expiresAt must be in the future");
        }
        if (!lockdown.tryAllowNewGrant()) {
            throw new LockdownActiveException();
        }
        users.lockShared(ownerUserId).filter(AppUser::isActive)
                .orElseThrow(() -> new DomainException("This account cannot create API keys"));
        String secret = ApiKeySecret.generate(random);
        return new CreatedApiKey(apiKeys.save(newKey(ownerUserId, name, roles, secret, expiresAt)), secret);
    }

    /**
     * Creates a key for a person signed in to the web UI. A lock down refuses it, like any other new authorization
     * asked for with a session.
     *
     * @throws LockdownActiveException while locked down
     */
    @Transactional
    public CreatedApiKey createUnlessLockedDown(UUID ownerUserId, String name, Set<Role> roles, Instant expiresAt) {
        if (!lockdown.tryAllowNewGrant()) {
            throw new LockdownActiveException();
        }
        return create(ownerUserId, name, roles, expiresAt);
    }

    /**
     * The valid key that matches the secret and its owner, if any. A revoked, expired or unknown key, and the key
     * of a disabled user, look the same.
     */
    @AcrossOwners
    @Transactional
    public Optional<AuthenticatedKey> authenticate(String secret) {
        if (!ApiKeySecret.isWellFormed(secret)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<ApiKey> valid = apiKeys.findByKeyHash(ApiKeySecret.hash(secret))
                .filter(key -> key.isActive(now));
        Optional<AuthenticatedKey> authenticated = valid.flatMap(key -> users.findById(key.ownerUserId())
                .filter(AppUser::isActive)
                .map(owner -> new AuthenticatedKey(key, owner)));
        authenticated.ifPresent(found -> apiKeys.recordUse(found.key().id(), now, now.minus(USE_RESOLUTION)));
        return authenticated;
    }

    @Transactional
    public List<ApiKey> list(UUID ownerUserId, PageRequest page) {
        return apiKeys.findByOwner(ownerUserId, page);
    }

    /**
     * Revokes the key. Revoking a key that is already revoked changes nothing.
     *
     * @return false when this user has no key with this id
     */
    @Transactional
    public boolean revoke(UUID ownerUserId, UUID id) {
        Optional<ApiKey> found = apiKeys.findByIdAndOwner(id, ownerUserId);
        found.filter(key -> !key.isRevoked()).ifPresent(key -> apiKeys.save(key.revoked(clock.instant())));
        return found.isPresent();
    }

    /**
     * Reports whether the bootstrap key is still active while other keys exist. Keys are read a page at a time.
     */
    @AcrossOwners
    @Transactional
    public boolean bootstrapKeyLingers() {
        BootstrapKeyPolicy policy = new BootstrapKeyPolicy(clock.instant());
        for (int page = 0;; page++) {
            List<ApiKey> batch = apiKeys.findAllOfEveryOwner(new PageRequest(page, BOOTSTRAP_SCAN_PAGE_SIZE));
            batch.forEach(policy::observe);
            if (batch.size() < BOOTSTRAP_SCAN_PAGE_SIZE) {
                return policy.lingers();
            }
        }
    }

    /**
     * Creates an admin key for the user when no active administrator has an active one, which happens when a lock
     * down revoked every key from the web UI, so that the CLI and REST work again without a visit to the web UI.
     */
    @Transactional
    public Optional<CreatedApiKey> createIfNoActiveAdmin(UUID ownerUserId, String name) {
        Instant now = clock.instant();
        for (int page = 0;; page++) {
            List<ApiKey> batch = apiKeys.findAllOfEveryOwner(new PageRequest(page, BOOTSTRAP_SCAN_PAGE_SIZE));
            if (batch.stream().anyMatch(key -> key.isActive(now) && key.grantedRoles().contains(Role.ADMIN)
                    && ownerAdministers(key))) {
                return Optional.empty();
            }
            if (batch.size() < BOOTSTRAP_SCAN_PAGE_SIZE) {
                return Optional.of(create(ownerUserId, name, EnumSet.of(Role.ADMIN)));
            }
        }
    }

    /**
     * Registers the given secret as an admin key when the server has no API key at all.
     *
     * @return true when the key was registered
     * @throws IllegalArgumentException when the secret is too weak to be an API key
     */
    @AcrossOwners
    @Transactional
    public boolean registerBootstrapKey(String secret) {
        if (!ApiKeySecret.isWellFormed(secret)) {
            throw new IllegalArgumentException("The bootstrap API key must start with " + ApiKeySecret.MARKER
                    + " and have at least " + ApiKeySecret.MINIMUM_LENGTH + " printable characters without spaces");
        }
        if (!apiKeys.isEmpty()) {
            return false;
        }
        UUID owner = users.findBootstrapAdmin()
                .orElseThrow(() -> new IllegalStateException("There is no bootstrap administrator to own the key"))
                .id();
        apiKeys.save(newKey(owner, BOOTSTRAP_KEY_NAME, EnumSet.of(Role.ADMIN), secret, null));
        return true;
    }

    private boolean ownerAdministers(ApiKey key) {
        return users.findById(key.ownerUserId()).map(owner -> owner.administersInstance(key.grantedRoles()))
                .orElse(false);
    }

    private ApiKey newKey(UUID ownerUserId, String name, Set<Role> roles, String secret, Instant expiresAt) {
        return new ApiKey(UUID.randomUUID(), ownerUserId, name, ApiKeySecret.hash(secret), ApiKeySecret.prefix(secret), roles,
                clock.instant(), null, expiresAt, null);
    }
}
