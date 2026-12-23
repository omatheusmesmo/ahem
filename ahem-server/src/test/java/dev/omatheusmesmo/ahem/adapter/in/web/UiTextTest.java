package dev.omatheusmesmo.ahem.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UiTextTest {

    @ParameterizedTest
    @CsvSource({
            "NEEDS_ATTENTION, Needs attention, needs attention",
            "LINKEDIN_DOCUMENT, LinkedIn document, LinkedIn document",
            "YOUTUBE, YouTube, YouTube",
            "X, X, X",
            "X_THREAD, X thread, X thread",
            "publish_now, Publish now, publish now"
    })
    void aConstantReadsAsWords(String constant, String human, String words) {
        assertEquals(human, UiText.human(constant));
        assertEquals(words, UiText.words(constant));
    }

    @Test
    void anInstantNamesItsZone() {
        Instant instant = Instant.parse("2026-12-22T18:57:41.123456Z");

        assertEquals("2026-12-22 18:57 UTC", UiText.minute(instant));
        assertEquals("2026-12-22 18:57:41 UTC", UiText.second(instant));
    }
}
