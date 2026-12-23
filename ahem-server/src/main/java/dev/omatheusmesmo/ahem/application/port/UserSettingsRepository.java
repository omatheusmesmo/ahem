package dev.omatheusmesmo.ahem.application.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.vault.SealedValue;

public interface UserSettingsRepository {

    /**
     * @param xMonthlyBudgetUsd the budget of the user for X, or null for the default of the instance
     * @param webhook the sealed webhook of the user, or null when they have none
     */
    record Stored(BigDecimal xMonthlyBudgetUsd, SealedValue webhook) {
    }

    Optional<Stored> find(UUID ownerId);

    void save(UUID ownerId, Stored settings, Instant now);

    /** Stores the same webhook sealed again, only if the stored one is still {@code expected}. */
    boolean resealWebhook(UUID ownerId, SealedValue expected, SealedValue sealed);

    /** For rotation and provider migration of the vault. */
    List<UUID> ownersWithWebhookAcrossOwners();
}
