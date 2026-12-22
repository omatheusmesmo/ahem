package dev.omatheusmesmo.ahem.support;

import java.time.Duration;
import java.time.Instant;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;

/**
 * The server accepts one time step either side of its own. A code of the previous step leaves the current and the
 * next one unused, but it stops being accepted at the next step boundary, so it is only taken when that boundary is
 * far enough for the request to arrive first.
 */
public final class TotpSteps {

    static final Duration MARGIN = Duration.ofSeconds(3);

    private TotpSteps() {
    }

    /** The step before the current one, after waiting out the boundary when it is closer than the margin. */
    public static long previousStep() {
        for (Duration wait = waitBefore(Instant.now()); !wait.isZero(); wait = waitBefore(Instant.now())) {
            sleep(wait);
        }
        return TotpCodec.timeStep(Instant.now()) - 1;
    }

    static Duration waitBefore(Instant now) {
        long periodMillis = Duration.ofSeconds(TotpCodec.PERIOD_SECONDS).toMillis();
        Duration left = Duration.ofMillis(periodMillis - Math.floorMod(now.toEpochMilli(), periodMillis));
        return left.compareTo(MARGIN) < 0 ? left : Duration.ZERO;
    }

    private static void sleep(Duration wait) {
        try {
            Thread.sleep(wait);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
