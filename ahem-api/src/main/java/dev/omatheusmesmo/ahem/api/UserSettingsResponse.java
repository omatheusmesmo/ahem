package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;

/**
 * The settings of the caller. The webhook address and secret are never returned.
 */
public record UserSettingsResponse(BigDecimal xMonthlyBudgetUsd, boolean webhookConfigured) {
}
