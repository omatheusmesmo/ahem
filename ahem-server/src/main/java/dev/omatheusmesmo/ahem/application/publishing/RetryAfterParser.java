package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

/**
 * Shared parser for HTTP {@code Retry-After} and network-specific rate-limit headers.
 */
public final class RetryAfterParser {

    private RetryAfterParser() {
    }

    public static Duration parseRetryAfter(String headerValue, Clock clock) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        String trimmed = headerValue.trim();
        try {
            return Duration.ofSeconds(Math.max(0, Long.parseLong(trimmed)));
        } catch (NumberFormatException ignored) {
            Duration fromHttpDate = parseHttpDate(trimmed, clock);
            if (fromHttpDate != null) {
                return fromHttpDate;
            }
            return parseIsoInstant(trimmed, clock);
        }
    }

    public static Duration parseEpochSecondsReset(String headerValue, Clock clock, Duration fallback) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        try {
            long epochSeconds = Long.parseLong(headerValue.trim());
            Duration wait = Duration.between(clock.instant(), Instant.ofEpochSecond(epochSeconds));
            return wait.isNegative() ? Duration.ZERO : wait;
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    public static Duration parseInstagramBusinessUseCaseDelay(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        JqValue usage;
        try {
            usage = JqValues.parse(headerValue);
        } catch (RuntimeException ignored) {
            return null;
        }
        Duration longestDelay = null;
        for (JqValue group : usage.asMap().values()) {
            for (JqValue limit : group.asList()) {
                long minutes = limit.getField("estimated_time_to_regain_access").asLong(-1);
                if (minutes > 0) {
                    Duration delay = Duration.ofMinutes(minutes);
                    if (longestDelay == null || delay.compareTo(longestDelay) > 0) {
                        longestDelay = delay;
                    }
                }
            }
        }
        return longestDelay;
    }

    public static Duration max(Duration first, Duration second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.compareTo(second) >= 0 ? first : second;
    }

    private static Duration parseHttpDate(String value, Clock clock) {
        try {
            Instant retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            Duration delay = Duration.between(clock.instant(), retryAt);
            return delay.isNegative() ? Duration.ZERO : delay;
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static Duration parseIsoInstant(String value, Clock clock) {
        try {
            Instant retryAt = Instant.parse(value);
            Duration delay = Duration.between(clock.instant(), retryAt);
            return delay.isNegative() ? Duration.ZERO : delay;
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
