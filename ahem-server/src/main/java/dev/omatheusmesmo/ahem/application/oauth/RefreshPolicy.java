package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Duration;
import java.util.Objects;

/**
 * Declares whether a provider's tokens can be refreshed in the background or require manual
 * re-authorization when expiry approaches.
 */
public record RefreshPolicy(
        boolean refreshable,
        Duration refreshBeforeExpiry,
        Duration warningBeforeExpiry,
        Duration minAgeBeforeRefresh) {

    public static RefreshPolicy refreshable(Duration refreshBeforeExpiry) {
        return new RefreshPolicy(true, Objects.requireNonNull(refreshBeforeExpiry, "refreshBeforeExpiry"), null, null);
    }

    public static RefreshPolicy refreshable(Duration refreshBeforeExpiry, Duration warningBeforeExpiry) {
        return new RefreshPolicy(true, Objects.requireNonNull(refreshBeforeExpiry, "refreshBeforeExpiry"),
                Objects.requireNonNull(warningBeforeExpiry, "warningBeforeExpiry"), null);
    }

    /**
     * @param minAgeBeforeRefresh the token must be at least this old before a refresh is attempted.
     *        Instagram rejects {@code ig_refresh_token} during the first 24 hours.
     */
    public static RefreshPolicy refreshable(Duration refreshBeforeExpiry, Duration warningBeforeExpiry,
            Duration minAgeBeforeRefresh) {
        return new RefreshPolicy(true, Objects.requireNonNull(refreshBeforeExpiry, "refreshBeforeExpiry"),
                warningBeforeExpiry, Objects.requireNonNull(minAgeBeforeRefresh, "minAgeBeforeRefresh"));
    }

    public static RefreshPolicy reauthOnly(Duration warningBeforeExpiry) {
        return new RefreshPolicy(false, null, Objects.requireNonNull(warningBeforeExpiry, "warningBeforeExpiry"),
                null);
    }
}
