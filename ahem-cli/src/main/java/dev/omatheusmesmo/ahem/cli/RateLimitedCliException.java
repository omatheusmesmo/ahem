package dev.omatheusmesmo.ahem.cli;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** A 429, from Ahem or from something in front of it. The CLI never repeats the request. */
final class RateLimitedCliException extends CliException {

    static final int STATUS = 429;

    private static final String IN_FRONT_TITLE = "Rate limited in front of Ahem";
    private static final String IN_FRONT = "A rate limit of a proxy or firewall in front of the server refused the request. ";

    private final Long waitSeconds;

    private RateLimitedCliException(String title, String detail, String instance, String errorId, Long waitSeconds) {
        super(CliException.FAILURE, STATUS, title, detail, instance, errorId);
        this.waitSeconds = waitSeconds;
    }

    static RateLimitedCliException byAhem(String title, String detail, String instance, String errorId,
            Long waitSeconds) {
        return new RateLimitedCliException(title, detail, instance, errorId, waitSeconds);
    }

    static RateLimitedCliException inFrontOfAhem(Long waitSeconds) {
        String wait = waitSeconds == null
                ? "The answer did not say how long to wait before trying again"
                : "Wait " + waitSeconds + (waitSeconds == 1 ? " second" : " seconds") + " before trying again";
        return new RateLimitedCliException(IN_FRONT_TITLE, IN_FRONT + wait, null, null, waitSeconds);
    }

    /**
     * The wait a {@code Retry-After} header asks for, given as seconds or as an HTTP date, or null when there is no
     * header or it cannot be read.
     */
    static Long waitSeconds(String retryAfter, Instant now) {
        if (retryAfter == null) {
            return null;
        }
        String value = retryAfter.strip();
        try {
            if (value.matches("\\d+")) {
                return Long.valueOf(value);
            }
            Instant retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            Duration wait = Duration.between(now, retryAt);
            if (wait.isNegative()) {
                return 0L;
            }
            return wait.toSeconds() + (wait.getNano() > 0 ? 1 : 0);
        } catch (NumberFormatException | DateTimeParseException unreadable) {
            return null;
        }
    }

    @Override
    public Long retryAfterSeconds() {
        return waitSeconds;
    }
}
