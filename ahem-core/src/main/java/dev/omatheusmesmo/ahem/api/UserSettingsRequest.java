package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

/**
 * The settings of the caller, replaced as a whole. A missing value removes the setting.
 */
public record UserSettingsRequest(
        @DecimalMin("0") @DecimalMax("1000000") BigDecimal xMonthlyBudgetUsd,
        @Size(max = 2048) String webhookUrl,
        @Size(min = 16, max = 512) String webhookSecret) {

    @Override
    public String toString() {
        return "UserSettingsRequest[xMonthlyBudgetUsd=" + xMonthlyBudgetUsd + "]";
    }
}
