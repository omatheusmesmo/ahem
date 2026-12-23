package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Instant;
import java.util.Objects;

import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * @param reauthRequiredBy when the connection stops working unless the user connects again, or null when no
 *        date is known
 * @param renewable whether Ahem renews the tokens by itself
 */
public record AccountHealth(
        SocialAccount account,
        AccountHealthStatus healthStatus,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        Instant reauthRequiredBy,
        boolean renewable,
        Integer publishingQuotaUsed,
        Integer publishingQuotaLimit,
        String permissionHint) {

    /** When the connection ends as it stands, or null when no date is known. */
    public Instant connectionExpiresAt() {
        return renewable ? refreshTokenExpiresAt : accessTokenExpiresAt;
    }

    public AccountHealth {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(healthStatus, "healthStatus");
    }

    public AccountHealth(
            SocialAccount account,
            AccountHealthStatus healthStatus,
            Instant accessTokenExpiresAt,
            Instant refreshTokenExpiresAt,
            Instant reauthRequiredBy,
            boolean renewable) {
        this(account, healthStatus, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy, renewable, null,
                null, null);
    }

    public AccountHealth withStatus(AccountHealthStatus status) {
        return new AccountHealth(account, status, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy,
                renewable, publishingQuotaUsed, publishingQuotaLimit, permissionHint);
    }

    public AccountHealth withPublishingQuota(Integer publishingQuotaUsed, Integer publishingQuotaLimit,
            String permissionHint) {
        return new AccountHealth(account, healthStatus, accessTokenExpiresAt, refreshTokenExpiresAt, reauthRequiredBy,
                renewable, publishingQuotaUsed, publishingQuotaLimit, permissionHint);
    }
}
