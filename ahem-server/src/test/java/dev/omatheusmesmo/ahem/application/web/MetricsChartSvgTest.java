package dev.omatheusmesmo.ahem.application.web;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;

class MetricsChartSvgTest {

    @Test
    void rendersDecorativeInlineSvgColouredByFormat() {
        SeriesMetricRowResponse carousel = row("01", "linkedin", "carousel", 1500L);
        SeriesMetricRowResponse video = row("02", "linkedin", "video", 900L);

        String svg = MetricsChartSvg.render(List.of(carousel, video));

        assertNotNull(svg);
        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("aria-hidden=\"true\""));
        assertTrue(svg.contains("role=\"presentation\""));
        assertTrue(svg.contains("data-format=\"carousel\""));
        assertTrue(svg.contains("data-format=\"video\""));
        assertTrue(svg.contains("1500"));
        assertTrue(svg.contains("900"));
    }

    @Test
    void returnsNullWhenNoPositiveImpressions() {
        SeriesMetricRowResponse empty = row("01", "x", "thread", null);
        assertNull(MetricsChartSvg.render(List.of(empty)));
        assertNull(MetricsChartSvg.render(List.of()));
    }

    private static SeriesMetricRowResponse row(String post, String network, String format, Long impressions) {
        return new SeriesMetricRowResponse(
                UUID.randomUUID(),
                1,
                post,
                network,
                format,
                "2026-12-10 09:00",
                format,
                48,
                impressions,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }
}
