package dev.omatheusmesmo.ahem.support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;

class TotpStepsTest {

    private static final byte[] SECRET = new byte[TotpCodec.SECRET_BYTES];

    @Test
    void aCodeOfThePreviousStepIsStillAcceptedWhenTheRequestTakesAlmostTheMargin() {
        Instant boundary = Instant.ofEpochSecond(TotpCodec.PERIOD_SECONDS * 1000);
        for (long before = 0; before < TotpCodec.PERIOD_SECONDS * 1000; before++) {
            Instant now = boundary.minusMillis(before);
            Instant computed = now.plus(TotpSteps.waitBefore(now));
            long step = TotpCodec.timeStep(computed) - 1;
            String code = TotpCodec.generateCodeForStep(SECRET, step, TotpCodec.DIGITS);
            Instant verified = computed.plus(TotpSteps.MARGIN).minusMillis(1);

            assertTrue(TotpCodec.verify(SECRET, code, verified, null).isPresent(),
                    () -> "rejected when asked for at " + now);
        }
    }
}
