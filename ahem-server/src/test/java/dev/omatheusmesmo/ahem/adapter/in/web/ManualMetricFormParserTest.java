package dev.omatheusmesmo.ahem.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.web.ManualMetricFormParser.ParsedManualMetrics;

class ManualMetricFormParserTest {

    @Test
    void parsesValidNonNegativeValuesAndNote() {
        ParsedManualMetrics parsed = ManualMetricFormParser.parse(
                "1200", "45", "6", "3", "18", "9", "4", "11", "0", "12.5", "  checked analytics  ");

        assertEquals(1200L, parsed.values().impressions());
        assertEquals(45L, parsed.values().likes());
        assertEquals(6L, parsed.values().comments());
        assertEquals(3L, parsed.values().reposts());
        assertEquals(18L, parsed.values().saves());
        assertEquals(9L, parsed.values().profileVisits());
        assertEquals(4L, parsed.values().follows());
        assertEquals(11L, parsed.values().linkClicks());
        assertEquals(0L, parsed.values().videoViews());
        assertEquals(new BigDecimal("12.5"), parsed.values().avgWatchSeconds());
        assertEquals("checked analytics", parsed.note());
    }

    @Test
    void rejectsNegativeInteger() {
        assertThrows(IllegalArgumentException.class, () -> ManualMetricFormParser.parse(
                "-5", "", "", "", "", "", "", "", "", "", ""));
    }

    @Test
    void rejectsNonNumericInput() {
        assertThrows(IllegalArgumentException.class, () -> ManualMetricFormParser.parse(
                "abc", "", "", "", "", "", "", "", "", "", ""));
    }

    @Test
    void rejectsAllBlankSubmission() {
        assertThrows(IllegalArgumentException.class, () -> ManualMetricFormParser.parse(
                "", " ", null, "", "", "", "", "", "", "", "   "));
    }

    @Test
    void allowsPartialFields() {
        ParsedManualMetrics parsed = ManualMetricFormParser.parse(
                "500", "", null, "", "10", "", "", "", "", "", "");

        assertEquals(500L, parsed.values().impressions());
        assertNull(parsed.values().likes());
        assertEquals(10L, parsed.values().saves());
        assertNull(parsed.note());
    }
}
