package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.MutableClock;

class PublicMediaRequestsTest {

    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");

    private final MutableClock clock = new MutableClock();

    private PublicMediaRequests startedAtStart() {
        clock.fix(START);
        return new PublicMediaRequests(clock);
    }

    @Test
    void anUnknownPublicationWasNeverRequested() {
        PublicMediaRequests requests = startedAtStart();

        assertTrue(requests.neverRequested(UUID.randomUUID(), START));
    }

    @Test
    void aServedPublicationWasRequested() {
        PublicMediaRequests requests = startedAtStart();
        UUID publication = UUID.randomUUID();

        requests.served(publication);

        assertFalse(requests.neverRequested(publication, START));
    }

    @Test
    void nothingIsClaimedAboutTheTimeBeforeTheInstanceStarted() {
        PublicMediaRequests requests = startedAtStart();

        assertFalse(requests.neverRequested(UUID.randomUUID(), START.minusSeconds(1)));
    }

    @Test
    void evictingTheOldestEntryForgetsEverythingBeforeIt() {
        PublicMediaRequests requests = startedAtStart();
        clock.advance(Duration.ofMinutes(1));
        UUID oldest = UUID.randomUUID();
        requests.served(oldest);
        Instant oldestServedAt = clock.instant();
        clock.advance(Duration.ofMinutes(1));

        for (int i = 0; i < PublicMediaRequests.MAX_ENTRIES; i++) {
            requests.served(UUID.randomUUID());
        }

        assertFalse(requests.neverRequested(oldest, oldestServedAt.minusSeconds(1)));
        assertFalse(requests.neverRequested(UUID.randomUUID(), oldestServedAt.minusSeconds(1)));
        assertTrue(requests.neverRequested(UUID.randomUUID(), oldestServedAt));
    }
}
