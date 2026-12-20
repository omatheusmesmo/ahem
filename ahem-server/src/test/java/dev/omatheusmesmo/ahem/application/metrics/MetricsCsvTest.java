package dev.omatheusmesmo.ahem.application.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.domain.MetricValues;

class MetricsCsvTest {

    @Test
    void formatsGoldenCsvWithQuotingAndDerivedValues() {
        SeriesMetricRowResponse row1 = new SeriesMetricRowResponse(
                UUID.randomUUID(),
                1,
                "01",
                "instagram",
                "carousel",
                "2026-12-10 12:00",
                "carousel",
                48,
                2500L,
                140L,
                12L,
                8L,
                35L,
                90L,
                15L,
                22L,
                null,
                null,
                MetricValues.per1000(35L, 2500L),
                MetricValues.per1000(140L, 2500L),
                MetricValues.per1000(12L, 2500L),
                MetricValues.per1000(8L, 2500L),
                MetricValues.per1000(90L, 2500L),
                MetricValues.per1000(15L, 2500L),
                MetricValues.per1000(22L, 2500L),
                "hook worked, \"great\" saves");

        SeriesMetricRowResponse row2 = new SeriesMetricRowResponse(
                UUID.randomUUID(),
                2,
                "02",
                "youtube",
                "short",
                "2026-12-11 17:00",
                null,
                48,
                1000L,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                850L,
                new BigDecimal("18.40"),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "line one\nline two");

        String expected = "post,network,format,posted_at_brt,linkedin_format,impressions,likes,"
                + "comments,reposts,saves,profile_visits,follows,link_clicks,video_views,avg_watch_seconds,"
                + "saves_per_1000,notes\n"
                + "01,instagram,carousel,2026-12-10 12:00,carousel,2500,140,12,8,35,90,15,22,,,14.00,"
                + "\"hook worked, \"\"great\"\" saves\"\n"
                + "02,youtube,short,2026-12-11 17:00,,1000,,,,,,,,850,18.40,,\"line one\nline two\"\n";

        assertEquals(expected, MetricsCsv.format(List.of(row1, row2)));
    }

    @Test
    void computesPer1000WithHalfUpRoundingAndNullGuards() {
        assertEquals(new BigDecimal("12.35"), MetricValues.per1000(37L, 2997L));
        assertEquals(null, MetricValues.per1000(null, 1000L));
        assertEquals(null, MetricValues.per1000(10L, null));
        assertEquals(null, MetricValues.per1000(10L, 0L));
    }
}
