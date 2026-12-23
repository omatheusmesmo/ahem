package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.UserSettingsRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.SealedValue;

@ApplicationScoped
class UserSettingsRepositoryAdapter implements UserSettingsRepository {

    private final PanacheUserSettingsRepository settings;

    UserSettingsRepositoryAdapter(PanacheUserSettingsRepository settings) {
        this.settings = settings;
    }

    @Override
    @Transactional
    public Optional<Stored> find(UUID ownerId) {
        return settings.findByIdOptional(ownerId).map(entity -> new Stored(entity.xMonthlyBudgetUsd,
                entity.webhookCiphertext == null ? null
                        : new SealedValue(entity.webhookProvider, entity.webhookCiphertext, entity.webhookNonce,
                                entity.webhookKeyVersion)));
    }

    @Override
    @Transactional
    public void save(UUID ownerId, Stored stored, Instant now) {
        UserSettingsEntity entity = settings.findById(ownerId);
        if (entity == null) {
            entity = new UserSettingsEntity();
            entity.ownerUserId = ownerId;
        }
        SealedValue webhook = stored.webhook();
        entity.xMonthlyBudgetUsd = stored.xMonthlyBudgetUsd();
        entity.webhookProvider = webhook == null ? null : webhook.provider();
        entity.webhookCiphertext = webhook == null ? null : webhook.ciphertext();
        entity.webhookNonce = webhook == null ? null : webhook.nonce();
        entity.webhookKeyVersion = webhook == null ? null : webhook.keyVersion();
        entity.updatedAt = now;
        settings.persist(entity);
    }

    @Override
    @Transactional
    public boolean resealWebhook(UUID ownerId, SealedValue expected, SealedValue sealed) {
        return settings.update("webhookProvider = ?1, webhookCiphertext = ?2, webhookNonce = ?3, "
                + "webhookKeyVersion = ?4 where ownerUserId = ?5 and webhookNonce = ?6", sealed.provider(),
                sealed.ciphertext(), sealed.nonce(), sealed.keyVersion(), ownerId, expected.nonce()) == 1;
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<UUID> ownersWithWebhookAcrossOwners() {
        return settings.find("webhookCiphertext is not null").stream()
                .map(entity -> entity.ownerUserId)
                .toList();
    }
}
