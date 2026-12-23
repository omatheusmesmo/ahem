package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Instant;
import java.util.Objects;

import dev.omatheusmesmo.ahem.domain.SocialAccount;

public record AccountHealth(
        SocialAccount account,
        AccountHealthStatus healthStatus,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        Instant reauthRequiredBy,
        Integer publishingQuotaUsed,
        Integer publishingQuotaLimit,
        String permissionHint) {

    public AccountHealth {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(healthStatus, "healthStatus");
    }

    public AccountHealth(
            SocialAccount account,
            AccountHealthStatus healthStatus,
            Instant accessTokenExpiresAt,
            Instant refreshTokenExpiresAt,
            Instant reauthRequiredBy) {
        this(account, healthStatus, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy, null, null, null);
    }

    public AccountHealth withStatus(AccountHealthStatus status) {
        return new AccountHealth(account, status, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy,
                publishingQuotaUsed, publishingQuotaLimit, permissionHint);
    }

    public AccountHealth withPublishingQuota(Integer publishingQuotaUsed, Integer publishingQuotaLimit,
            String permissionHint) {
        return new AccountHealth(account, healthStatus, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy,
                publishingQuotaUsed, publishingQuotaLimit, permissionHint);
    }
}
