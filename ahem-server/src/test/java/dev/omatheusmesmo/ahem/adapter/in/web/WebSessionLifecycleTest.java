package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedIn;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedOut;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.sessionId;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.signIn;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.RetentionRepository;
import dev.omatheusmesmo.ahem.application.port.WebSessionRepository;
import dev.omatheusmesmo.ahem.application.retention.RetentionRule;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.WebSession;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * What only shows from inside: when the row is written, which cookies have no row, and what retention removes.
 */
@AcrossOwners
@QuarkusTest
class WebSessionLifecycleTest {

    @Inject
    MutableClock clock;

    @Inject
    WebSessionRepository sessions;

    @Inject
    RetentionRepository retention;

    @Inject
    AppUserRepository users;

    @Inject
    WebSessionCodec codec;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void lastSeenIsWrittenAtMostOnceAMinute() {
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fix(start);
        String agent = "seen-" + UUID.randomUUID();
        String session = signIn(agent);
        UUID id = UUID.fromString(sessionId(session, agent));

        for (int request = 0; request < 3; request++) {
            clock.advance(Duration.ofSeconds(19));
            assertSignedIn(session);
        }
        assertEquals(start, stored(id).lastSeenAt());

        clock.advance(Duration.ofSeconds(3));
        IntStream.range(0, 8).parallel().forEach(request -> assertSignedIn(session));
        assertEquals(start.plus(Duration.ofMinutes(1)), stored(id).lastSeenAt());
    }

    @Test
    void theUpdateItselfRefusesASecondWriteWithinTheInterval() {
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fix(start);
        String agent = "touch-" + UUID.randomUUID();
        UUID id = UUID.fromString(sessionId(signIn(agent), agent));
        Instant later = start.plus(Duration.ofMinutes(2));

        sessions.touch(id, later, "198.51.100.1", later.plusSeconds(600), later.minusSeconds(60));
        sessions.touch(id, later.plusSeconds(1), "198.51.100.2", later.plusSeconds(601), later.minusSeconds(59));

        assertEquals(later, stored(id).lastSeenAt());
        assertEquals("198.51.100.1", stored(id).lastSeenAddress());
    }

    @Test
    void aCookieWithoutAServerSideSessionIsSignedOut() {
        AppUser admin = users.findByUsername(SecurityTestResource.ADMIN_USERNAME).orElseThrow();
        Instant now = Instant.now();
        String beforeTheUpgrade = codec.encodeSession(new WebSessionInfo(UUID.randomUUID(), admin.id(),
                admin.username(), admin.sessionVersion(), now, now, now, false));

        assertSignedOut(beforeTheUpgrade);
    }

    @Test
    void cookiesThatFailValidationAreRemovedAndNeverAuthenticate() {
        TestUsers.TestUser invited = TestUsers.create("editor");
        AppUser user = users.findByUsername(invited.username()).orElseThrow();
        Instant now = Instant.now();
        Instant longAgo = now.minus(Duration.ofDays(2));
        List<WebSessionInfo> unusable = List.of(
                sessionOf(user, user.sessionVersion() - 1, now, now),
                sessionOf(user, user.sessionVersion(), longAgo, now),
                sessionOf(user, user.sessionVersion(), now, longAgo),
                new WebSessionInfo(UUID.randomUUID(), UUID.randomUUID(), user.username(), user.sessionVersion(),
                        now, now, now, false));

        unusable.forEach(info -> assertUnusable(codec.encodeSession(info)));

        String session = signIn("disabled-" + UUID.randomUUID());
        String ofTheDisabled = codec.encodeSession(sessionOf(user, user.sessionVersion(), now, now));
        users.save(user.disabled(now));

        assertUnusable(ofTheDisabled);
        assertSignedIn(session);
    }

    @Test
    void retentionRemovesRevokedAndExpiredRowsOnly() {
        String revokedAgent = "purge-revoked-" + UUID.randomUUID();
        String keptAgent = "purge-kept-" + UUID.randomUUID();
        String kept = signIn(keptAgent);
        String revoked = signIn(revokedAgent);
        UUID revokedId = UUID.fromString(sessionId(kept, revokedAgent));
        UUID keptId = UUID.fromString(sessionId(kept, keptAgent));
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, revoked)
                .formParam("csrf-token", TestUsers.csrfOf(revoked, "/ui/security"))
                .when().post("/ui/logout")
                .then().statusCode(303);
        Instant now = Instant.now();

        retention.delete(RetentionRule.WEB_SESSIONS, now.plusSeconds(1), now, 5000);

        assertTrue(sessions.findById(revokedId).isEmpty());
        assertTrue(sessions.findById(keptId).isPresent());

        retention.delete(RetentionRule.WEB_SESSIONS, stored(keptId).expiresAt().plusSeconds(1), now, 5000);

        assertTrue(sessions.findById(keptId).isEmpty());
        assertSignedOut(kept);
    }

    private static WebSessionInfo sessionOf(AppUser user, int version, Instant createdAt, Instant lastActiveAt) {
        return new WebSessionInfo(UUID.randomUUID(), user.id(), user.username(), version, createdAt, lastActiveAt,
                null, false);
    }

    private static void assertUnusable(String session) {
        ExtractableResponse<Response> signInPage = SessionCookieRecoveryTest.get("/ui/login", session);
        assertEquals(200, signInPage.statusCode());
        SessionCookieRecoveryTest.assertRemoved(signInPage);
        assertSignedOut(session);
    }

    private WebSession stored(UUID id) {
        return sessions.findById(id).orElseThrow();
    }
}
