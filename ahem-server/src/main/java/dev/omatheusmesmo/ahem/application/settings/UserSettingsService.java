package dev.omatheusmesmo.ahem.application.settings;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.UserSettingsRepository;
import dev.omatheusmesmo.ahem.application.port.UserSettingsRepository.Stored;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderLookup;
import dev.omatheusmesmo.ahem.application.vault.SealedValue;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * What each user sets for themselves: their X budget and where they are notified. The webhook address and its
 * secret are sealed with the vault key and never returned.
 */
@ApplicationScoped
public class UserSettingsService {

    public record Webhook(URI url, Secret secret) {
    }

    public record Settings(BigDecimal xMonthlyBudgetUsd, boolean webhookConfigured) {
    }

    private final UserSettingsRepository settings;
    private final AppUserRepository users;
    private final KeyProvider keyProvider;
    private final KeyProviderLookup lookup;
    private final Clock clock;

    public UserSettingsService(UserSettingsRepository settings, AppUserRepository users, KeyProvider keyProvider,
            KeyProviderLookup lookup, Clock clock) {
        this.settings = settings;
        this.users = users;
        this.keyProvider = keyProvider;
        this.lookup = lookup;
        this.clock = clock;
    }

    public Settings get(UUID ownerId) {
        return settings.find(ownerId)
                .map(stored -> new Settings(stored.xMonthlyBudgetUsd(), stored.webhook() != null))
                .orElseGet(() -> new Settings(null, false));
    }

    public Optional<BigDecimal> xMonthlyBudget(UUID ownerId) {
        return settings.find(ownerId).map(Stored::xMonthlyBudgetUsd);
    }

    /**
     * Replaces the settings of the user.
     *
     * @param webhookUrl the new address, or null to have none
     * @param webhookSecret signs the deliveries, or null to leave them unsigned
     */
    @Transactional
    public Settings save(UUID ownerId, BigDecimal xMonthlyBudgetUsd, String webhookUrl, String webhookSecret) {
        SealedValue webhook = null;
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            webhook = seal(ownerId, checked(ownerId, webhookUrl.strip()) + "\n"
                    + (webhookSecret == null ? "" : webhookSecret.strip()));
        }
        settings.save(ownerId, new Stored(xMonthlyBudgetUsd, webhook), clock.instant());
        return new Settings(xMonthlyBudgetUsd, webhook != null);
    }

    /** Changes only the budget. A null budget removes it. */
    @Transactional
    public void changeXMonthlyBudget(UUID ownerId, BigDecimal xMonthlyBudgetUsd) {
        SealedValue webhook = settings.find(ownerId).map(Stored::webhook).orElse(null);
        settings.save(ownerId, new Stored(xMonthlyBudgetUsd, webhook), clock.instant());
    }

    /** Changes only the webhook. A missing address removes it. */
    @Transactional
    public void changeWebhook(UUID ownerId, String webhookUrl, String webhookSecret) {
        save(ownerId, xMonthlyBudget(ownerId).orElse(null), webhookUrl, webhookSecret);
    }

    /**
     * The webhook of the user, unless it stopped being an address they may use.
     */
    public Optional<Webhook> webhook(UUID ownerId) {
        Optional<SealedValue> stored = settings.find(ownerId).map(Stored::webhook);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        byte[] plaintext = decrypt(ownerId, stored.get());
        try {
            String[] parts = new String(plaintext, StandardCharsets.UTF_8).split("\n", 2);
            URI url = URI.create(parts[0]);
            if (!isOperator(ownerId) && !WebhookDestinations.isPublicHttps(url)) {
                return Optional.empty();
            }
            Secret secret = parts.length < 2 || parts[1].isEmpty() ? null : Secret.of(parts[1]);
            return Optional.of(new Webhook(url, secret));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    public boolean isOperator(UUID ownerId) {
        return users.findById(ownerId).map(AppUser::isInstanceAdmin).orElse(false);
    }

    /**
     * Seals again every webhook that is not under the active provider and key version.
     *
     * @param sourceProvider only values of this provider, or null for all of them
     * @return how many were moved
     */
    @AcrossOwners
    public int reencrypt(String sourceProvider) {
        int count = 0;
        for (UUID ownerId : settings.ownersWithWebhookAcrossOwners()) {
            Optional<SealedValue> stored = settings.find(ownerId).map(Stored::webhook)
                    .filter(value -> isStale(value, sourceProvider));
            if (stored.isPresent() && reseal(ownerId, stored.get())) {
                count++;
            }
        }
        return count;
    }

    @AcrossOwners
    public long countNeedingReencryption(String sourceProvider) {
        return settings.ownersWithWebhookAcrossOwners().stream()
                .filter(ownerId -> settings.find(ownerId).map(Stored::webhook)
                        .filter(value -> isStale(value, sourceProvider)).isPresent())
                .count();
    }

    private boolean reseal(UUID ownerId, SealedValue stored) {
        byte[] plaintext = decrypt(ownerId, stored);
        try {
            return settings.resealWebhook(ownerId, stored, seal(ownerId,
                    new String(plaintext, StandardCharsets.UTF_8)));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private boolean isStale(SealedValue value, String sourceProvider) {
        if (sourceProvider != null && !sourceProvider.isBlank() && !sourceProvider.equals(value.provider())) {
            return false;
        }
        return !keyProvider.providerId().equals(value.provider())
                || keyProvider.activeVersion() != value.keyVersion();
    }

    private String checked(UUID ownerId, String webhookUrl) {
        URI url;
        try {
            url = URI.create(webhookUrl);
        } catch (IllegalArgumentException malformed) {
            throw new DomainException("The webhook URL is not a valid address");
        }
        boolean web = "https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme());
        if (!web || url.getHost() == null) {
            throw new DomainException("The webhook URL must be an http or https address");
        }
        if (!isOperator(ownerId) && !WebhookDestinations.isPublicHttps(url)) {
            throw new DomainException("The webhook URL must be a public address reached over https");
        }
        return webhookUrl;
    }

    private SealedValue seal(UUID ownerId, String value) {
        byte[] plaintext = value.getBytes(StandardCharsets.UTF_8);
        try {
            KeyProvider.Sealed sealed = keyProvider.encrypt(plaintext, associatedData(ownerId));
            return new SealedValue(keyProvider.providerId(), sealed.ciphertext(), sealed.nonce(),
                    sealed.keyVersion());
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("The vault could not encrypt a webhook", failure);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private byte[] decrypt(UUID ownerId, SealedValue stored) {
        try {
            return lookup.require(stored.provider()).decrypt(stored.keyVersion(), stored.ciphertext(), stored.nonce(),
                    associatedData(ownerId));
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("The vault could not decrypt a webhook", failure);
        }
    }

    private static byte[] associatedData(UUID ownerId) {
        return ("ahem:user-webhook:" + ownerId).getBytes(StandardCharsets.UTF_8);
    }
}
