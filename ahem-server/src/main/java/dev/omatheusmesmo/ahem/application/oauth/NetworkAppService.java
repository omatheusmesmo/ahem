package dev.omatheusmesmo.ahem.application.oauth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.NetworkAppRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderLookup;
import dev.omatheusmesmo.ahem.application.vault.SealedValue;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * The developer apps of the users, and the choice between them and the app of the instance. The instance app serves
 * the instance administrator, and other users only where {@code ahem.networks.<network>.shared-app.enabled} is on.
 */
@ApplicationScoped
public class NetworkAppService {

    private static final Logger LOG = Logger.getLogger(NetworkAppService.class);

    private final NetworkAppRepository apps;
    private final AppUserRepository users;
    private final OAuthConfig config;
    private final KeyProvider keyProvider;
    private final KeyProviderLookup lookup;
    private final Clock clock;

    public NetworkAppService(NetworkAppRepository apps, AppUserRepository users, OAuthConfig config,
            KeyProvider keyProvider, KeyProviderLookup lookup, Clock clock) {
        this.apps = apps;
        this.users = users;
        this.config = config;
        this.keyProvider = keyProvider;
        this.lookup = lookup;
        this.clock = clock;
    }

    public List<NetworkApp> list(UUID ownerId) {
        return apps.list(ownerId);
    }

    @Transactional
    public NetworkApp save(UUID ownerId, Network network, String clientId, Secret clientSecret) {
        return save(ownerId, network, clientId, clientSecret, null);
    }

    /**
     * @param configurationId the login configuration of the app, or null or blank for none
     * @throws DomainException when the network has no login configurations
     */
    @Transactional
    public NetworkApp save(UUID ownerId, Network network, String clientId, Secret clientSecret,
            String configurationId) {
        String newConfigurationId = configurationId == null || configurationId.isBlank() ? null
                : configurationId.strip();
        if (newConfigurationId != null && network != Network.INSTAGRAM) {
            throw new DomainException(
                    "Only an Instagram developer app has a configuration id");
        }
        Instant now = clock.instant();
        Optional<NetworkApp> existing = apps.findByNetwork(ownerId, network);
        String newClientId = clientId.strip();
        if (existing.isPresent() && !existing.get().clientId().equals(newClientId)
                && apps.isUsedByAnAccount(ownerId, existing.get().id())) {
            throw new NetworkAppInUseException("Disconnect the " + NetworkClientSettings.slug(network)
                    + " accounts that use this app before changing its client id");
        }
        NetworkApp app = new NetworkApp(existing.map(NetworkApp::id).orElseGet(UUID::randomUUID), ownerId, network,
                newClientId, newConfigurationId, existing.map(NetworkApp::createdAt).orElse(now), now);
        byte[] plaintext = clientSecret.reveal().strip().getBytes(StandardCharsets.UTF_8);
        try {
            apps.save(app, seal(app, plaintext));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
        return app;
    }

    /** @return whether the user had an app for the network */
    @Transactional
    public boolean delete(UUID ownerId, Network network) {
        Optional<NetworkApp> existing = apps.findByNetwork(ownerId, network);
        if (existing.isEmpty()) {
            return false;
        }
        if (apps.isUsedByAnAccount(ownerId, existing.get().id())) {
            throw new NetworkAppInUseException("Disconnect the " + NetworkClientSettings.slug(network)
                    + " accounts that use this app before removing it");
        }
        apps.delete(ownerId, existing.get().id());
        return true;
    }

    /** Whether this user may connect through the app of the instance. */
    public boolean mayUseInstanceApp(UUID ownerId, Network network) {
        return NetworkClientSettings.isSharedAppEnabled(config, network)
                || users.findById(ownerId).map(AppUser::isInstanceAdmin).orElse(false);
    }

    /**
     * The app for a new connection: the one asked for, or else the app of the user and then the app of the
     * instance.
     *
     * @param requested the app the user asked for, or null
     * @throws NetworkNotConfiguredException when the user has no app to use
     */
    @Transactional
    public AppConnection forConnection(UUID ownerId, Network network, AppSource requested) {
        Optional<NetworkApp> own = apps.findByNetwork(ownerId, network);
        if (own.isPresent() && requested != AppSource.INSTANCE) {
            return new AppConnection(own.get().id(), open(own.get()));
        }
        if (requested != AppSource.OWN && mayUseInstanceApp(ownerId, network)) {
            return new AppConnection(null, NetworkClientSettings.requireConfigured(config, network));
        }
        String slug = NetworkClientSettings.slug(network);
        throw new NetworkNotConfiguredException(network, "You have no developer app for " + slug
                + " to connect with: add your own on the Accounts page (/ui/accounts) or with PUT "
                + "/api/v1/me/network-apps/" + slug);
    }

    /** The credentials of one app of this user, or of the instance app when {@code appId} is null. */
    @Transactional
    public Optional<ResolvedClientCredentials> credentials(UUID ownerId, Network network, UUID appId) {
        if (appId != null) {
            return apps.findById(ownerId, appId).map(this::open);
        }
        if (!NetworkClientSettings.isConfigured(config, network) || !mayUseInstanceApp(ownerId, network)) {
            return Optional.empty();
        }
        return Optional.of(NetworkClientSettings.requireConfigured(config, network));
    }

    /** The credentials that issued the tokens of this account, which are the only ones that can refresh them. */
    public Optional<ResolvedClientCredentials> forAccount(SocialAccount account) {
        return credentials(account.ownerId(), account.network(), account.networkAppId());
    }

    /**
     * The app that issued the tokens of this account, also when its owner may not connect through it any more:
     * revoking those tokens is still right.
     */
    @Transactional
    public Optional<ResolvedClientCredentials> issuerCredentials(SocialAccount account) {
        if (account.networkAppId() != null) {
            return apps.findById(account.ownerId(), account.networkAppId()).map(this::open);
        }
        if (!NetworkClientSettings.isConfigured(config, account.network())) {
            return Optional.empty();
        }
        return Optional.of(NetworkClientSettings.requireConfigured(config, account.network()));
    }

    public ResolvedClientCredentials requireForAccount(SocialAccount account) {
        return forAccount(account).orElseThrow(() -> new NetworkNotConfiguredException(account.network(),
                "The developer app that connected this account is not available any more"));
    }

    /**
     * Seals again every client secret that is not under the active provider and key version.
     *
     * @param sourceProvider only secrets of this provider, or null for all of them
     * @return how many were moved
     */
    @AcrossOwners
    public int reencrypt(String sourceProvider) {
        int count = 0;
        for (NetworkApp app : apps.listAcrossOwners()) {
            if (reencryptOne(app, sourceProvider)) {
                count++;
            }
        }
        return count;
    }

    @AcrossOwners
    public long countNeedingReencryption(String sourceProvider) {
        return apps.listAcrossOwners().stream()
                .filter(app -> apps.findSecret(app.ownerId(), app.id())
                        .map(secret -> isStale(secret, sourceProvider))
                        .orElse(false))
                .count();
    }

    private boolean reencryptOne(NetworkApp app, String sourceProvider) {
        Optional<SealedValue> stored = apps.findSecret(app.ownerId(), app.id());
        if (stored.isEmpty() || !isStale(stored.get(), sourceProvider)) {
            return false;
        }
        byte[] plaintext = decrypt(app, stored.get());
        try {
            return apps.reseal(app.ownerId(), app.id(), stored.get(), seal(app, plaintext));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private boolean isStale(SealedValue secret, String sourceProvider) {
        if (sourceProvider != null && !sourceProvider.isBlank() && !sourceProvider.equals(secret.provider())) {
            return false;
        }
        return !keyProvider.providerId().equals(secret.provider())
                || keyProvider.activeVersion() != secret.keyVersion();
    }

    private ResolvedClientCredentials open(NetworkApp app) {
        SealedValue stored = apps.findSecret(app.ownerId(), app.id())
                .orElseThrow(() -> new IllegalStateException("Missing secret of developer app " + app.id()));
        byte[] plaintext = decrypt(app, stored);
        try {
            return new ResolvedClientCredentials(app.clientId(),
                    Secret.of(new String(plaintext, StandardCharsets.UTF_8)), false, app.configurationId());
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private SealedValue seal(NetworkApp app, byte[] plaintext) {
        try {
            KeyProvider.Sealed sealed = keyProvider.encrypt(plaintext, associatedData(app));
            return new SealedValue(keyProvider.providerId(), sealed.ciphertext(), sealed.nonce(),
                    sealed.keyVersion());
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("The vault could not encrypt a client secret", failure);
        }
    }

    private byte[] decrypt(NetworkApp app, SealedValue stored) {
        try {
            return lookup.require(stored.provider()).decrypt(stored.keyVersion(), stored.ciphertext(), stored.nonce(),
                    associatedData(app));
        } catch (KeyProviderCryptoException failure) {
            LOG.errorf("The client secret of developer app %s cannot be decrypted", app.id());
            throw new IllegalStateException("The vault could not decrypt a client secret", failure);
        }
    }

    private static byte[] associatedData(NetworkApp app) {
        return ("ahem:network-app:" + app.ownerId() + ":" + app.id() + ":" + app.network().name())
                .getBytes(StandardCharsets.UTF_8);
    }
}
