package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.DeviceSignIns;
import dev.omatheusmesmo.ahem.support.DeviceSignIns.DeviceSignIn;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

/** The rules that depend on time. It moves the clock of the application, so it has no integration test. */
@QuarkusTest
class DeviceAuthorizationTimingTest {

    private static final Duration PAST_THE_INTERVAL = Duration.ofSeconds(16);

    @Inject
    MutableClock clock;

    /**
     * The database keeps microseconds. An instant with finer digits can come back rounded up, a fraction of a
     * microsecond after the clock, and a code is then still pending at the very instant it expires.
     */
    @BeforeEach
    void pinTheClock() {
        clock.fix(Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    @AfterEach
    void releaseTheClock() {
        clock.reset();
    }

    @Test
    void aClientThatWaitsTheIntervalIsNotToldToSlowDown() {
        DeviceSignIn signIn = DeviceSignIns.start("reader");

        signIn.poll().then().body("error", equalTo("authorization_pending"));
        clock.advance(PAST_THE_INTERVAL);
        signIn.poll().then().body("error", equalTo("authorization_pending"));
        signIn.poll().then().body("error", equalTo("slow_down"));
        clock.advance(Duration.ofSeconds(11));
        signIn.poll().then()
                .body("error", equalTo("slow_down"))
                .body("error_description", containsString("20 seconds"));
    }

    @Test
    void anExpiredCodeCanNeitherBeApprovedNorRedeemed() {
        TestUser user = TestUsers.create("editor");
        String session = user.signIn();
        DeviceSignIn signIn = DeviceSignIns.start("reader");

        clock.advance(Duration.ofMinutes(10));

        signIn.poll().then().statusCode(400).body("error", equalTo("expired_token"));
        DeviceSignIns.lookUp(session, signIn.userCode())
                .then()
                .statusCode(400)
                .body(containsString("not waiting for a sign-in"));
    }

    @Test
    void approverNeedsAFreshSecondFactor() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        clock.advance(Duration.ofMinutes(16));
        DeviceSignIn signIn = DeviceSignIns.start("approver");

        DeviceSignIns.decide(session, signIn.userCode(), "approve", "approver")
                .then()
                .statusCode(200)
                .body(containsString("needs a fresh authenticator check"))
                .body(containsString("/ui/security/step-up?returnTo=%2Fui%2Fdevice"))
                .body(not(containsString("value=\"approve\"")));

        signIn.poll().then().body("error", equalTo("authorization_pending"));
    }
}
