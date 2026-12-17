package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Instant;
import java.util.Objects;

import dev.omatheusmesmo.ahem.domain.SocialAccount;

public record AccountHealth(
        SocialAccount account,
        AccountHealthStatus healthStatus,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        Instant reauthRequiredBy) {

    public AccountHealth {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(healthStatus, "healthStatus");
    }
}
