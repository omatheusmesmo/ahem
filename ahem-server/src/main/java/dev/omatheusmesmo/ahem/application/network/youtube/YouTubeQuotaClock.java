package dev.omatheusmesmo.ahem.application.network.youtube;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class YouTubeQuotaClock {

    public static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    private YouTubeQuotaClock() {
    }

    public static LocalDate quotaDate(Instant now) {
        return now.atZone(PACIFIC).toLocalDate();
    }

    public static Duration untilNextPacificMidnight(Instant now) {
        LocalDate nextDay = quotaDate(now).plusDays(1);
        Instant reset = nextDay.atStartOfDay(PACIFIC).toInstant();
        Duration wait = Duration.between(now, reset);
        return wait.isNegative() ? Duration.ZERO : wait;
    }
}
