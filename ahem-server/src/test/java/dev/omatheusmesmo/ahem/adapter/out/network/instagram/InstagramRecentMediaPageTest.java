package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;

class InstagramRecentMediaPageTest {

    private static final Instant WINDOW_START = Instant.parse("2026-12-17T09:55:00Z");
    private static final int PAGE_SIZE = InstagramMediaPages.PAGE_SIZE;

    @Test
    void anEmptyPageIsConclusive() {
        assertFalse(mayBeBeyond(List.of()));
    }

    @Test
    void aPageShorterThanTheLimitIsConclusiveEvenInsideTheWindow() {
        assertFalse(mayBeBeyond(insideTheWindow(PAGE_SIZE - 1)));
    }

    @Test
    void aFullPageInsideTheWindowLeavesTheNextPageOpen() {
        assertTrue(mayBeBeyond(insideTheWindow(PAGE_SIZE)));
    }

    @Test
    void anOldestEntryExactlyAtTheWindowStartIsNotPastIt() {
        List<RecentMedia> page = insideTheWindow(PAGE_SIZE - 1);
        page.add(media(WINDOW_START));

        assertTrue(mayBeBeyond(page));
    }

    @Test
    void anOldestEntryOneSecondBeforeTheWindowStartIsConclusive() {
        List<RecentMedia> page = insideTheWindow(PAGE_SIZE - 1);
        page.add(media(WINDOW_START.minusSeconds(1)));

        assertFalse(mayBeBeyond(page));
    }

    @Test
    void theOldestEntryCountsWhereverItIsOnThePage() {
        List<RecentMedia> page = insideTheWindow(PAGE_SIZE - 1);
        page.add(PAGE_SIZE / 2, media(WINDOW_START.minus(Duration.ofDays(1))));

        assertFalse(mayBeBeyond(page));
        Collections.reverse(page);
        assertFalse(mayBeBeyond(page));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "yesterday" })
    void anUnreadableTimestampKeepsAFullPageInconclusive(String timestamp) {
        List<RecentMedia> page = insideTheWindow(PAGE_SIZE - 2);
        page.add(media(WINDOW_START.minus(Duration.ofDays(1))));
        page.add(new RecentMedia("unreadable", "Another post", timestamp));

        assertTrue(mayBeBeyond(page));
    }

    @Test
    void aNullEntryKeepsAFullPageInconclusive() {
        List<RecentMedia> page = insideTheWindow(PAGE_SIZE - 2);
        page.add(media(WINDOW_START.minus(Duration.ofDays(1))));
        page.add(null);

        assertTrue(mayBeBeyond(page));
    }

    private static boolean mayBeBeyond(List<RecentMedia> page) {
        return InstagramFeedPublishing.matchMayBeBeyondPage(page, WINDOW_START, PAGE_SIZE);
    }

    private static List<RecentMedia> insideTheWindow(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> media(WINDOW_START.plusSeconds(count - index)))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static RecentMedia media(Instant instant) {
        return new RecentMedia("media-" + instant.getEpochSecond(), "Another post",
                InstagramMediaPages.timestamp(instant));
    }
}
