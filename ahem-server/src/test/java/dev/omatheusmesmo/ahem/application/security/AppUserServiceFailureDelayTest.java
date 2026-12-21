package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class AppUserServiceFailureDelayTest {

    @Test
    void noConfiguredDelayMeansNoPauseForAnyFailure() {
        assertEquals(Duration.ZERO, AppUserService.failureDelay(null));
        assertEquals(Duration.ZERO, AppUserService.failureDelay(Duration.ZERO));
        assertEquals(Duration.ZERO, AppUserService.failureDelay(Duration.ofSeconds(-1)));
    }

    @Test
    void theConfiguredDelayIsUsedAsItIsWhenItIsBelowTheCap() {
        assertEquals(Duration.ofMillis(200), AppUserService.failureDelay(Duration.ofMillis(200)));
        assertEquals(Duration.ofSeconds(5), AppUserService.failureDelay(Duration.ofSeconds(5)));
    }

    @Test
    void theConfiguredDelayIsCappedSoAFailureNeverWaitsLongerThanFiveSeconds() {
        assertEquals(Duration.ofSeconds(5), AppUserService.failureDelay(Duration.ofMinutes(1)));
    }
}
