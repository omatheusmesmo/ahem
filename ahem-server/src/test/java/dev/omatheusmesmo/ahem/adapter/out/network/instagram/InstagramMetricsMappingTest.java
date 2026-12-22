package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.InsightsResponse;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

class InstagramMetricsMappingTest {

    private final JqMapper mapper = JqMapper.create();

    @Test
    void imagePostReportsNoVideoViewsOrWatchTime() {
        String json = """
                {"data": [
                  {"name": "views", "values": [{"value": 10}]},
                  {"name": "ig_reels_avg_watch_time", "values": [{"value": 900}]}
                ]}
                """;

        MetricValues values = InstagramMetrics.mapResponse(PublicationFormat.INSTAGRAM_IMAGE,
                mapper.fromJson(json, InsightsResponse.class), null).values();

        assertEquals(10L, values.impressions());
        assertNull(values.videoViews());
        assertNull(values.avgWatchSeconds());
    }

    @Test
    void deserializesBothShapesAndMapsCarouselInsights() {
        String json = """
                {
                  "data": [
                    {"name": "views", "period": "lifetime", "values": [{"value": 1500}]},
                    {"name": "reach", "period": "lifetime", "values": [{"value": 1200}]},
                    {"name": "likes", "period": "lifetime", "total_value": {"value": 120}},
                    {"name": "comments", "period": "lifetime", "values": [{"value": 14}]},
                    {"name": "shares", "period": "lifetime", "total_value": {"value": 9}},
                    {"name": "saved", "period": "lifetime", "total_value": {"value": 45}},
                    {"name": "total_interactions", "period": "lifetime", "total_value": {"value": 188}},
                    {"name": "profile_visits", "period": "lifetime", "values": [{"value": 31}]},
                    {"name": "follows", "period": "lifetime", "total_value": {"value": 7}}
                  ]
                }
                """;
        InsightsResponse response = mapper.fromJson(json, InsightsResponse.class);
        CollectResult.Collected collected = InstagramMetrics.mapResponse(
                PublicationFormat.INSTAGRAM_CAROUSEL, response, null);

        MetricValues values = collected.values();
        assertEquals(1500L, values.impressions());
        assertEquals(120L, values.likes());
        assertEquals(14L, values.comments());
        assertEquals(9L, values.reposts());
        assertEquals(45L, values.saves());
        assertEquals(31L, values.profileVisits());
        assertEquals(7L, values.follows());
        assertNull(values.linkClicks());
        assertNull(values.videoViews());
        assertNull(values.avgWatchSeconds());
        assertEquals(new BigDecimal("30.00"), values.savesPer1000());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("views"));
    }

    @Test
    void mapsReelViewsToVideoViewsAndWatchTimeMillisToSeconds() {
        String json = """
                {
                  "data": [
                    {"name": "views", "total_value": {"value": 4200}},
                    {"name": "likes", "values": [{"value": 310}]},
                    {"name": "comments", "total_value": {"value": 22}},
                    {"name": "shares", "values": [{"value": 18}]},
                    {"name": "saved", "values": [{"value": 84}]},
                    {"name": "ig_reels_avg_watch_time", "values": [{"value": 14356}]}
                  ]
                }
                """;
        InsightsResponse response = mapper.fromJson(json, InsightsResponse.class);
        CollectResult.Collected collected = InstagramMetrics.mapResponse(
                PublicationFormat.INSTAGRAM_REEL, response, "profile_visits");

        MetricValues values = collected.values();
        assertEquals(4200L, values.impressions());
        assertEquals(4200L, values.videoViews());
        assertEquals(310L, values.likes());
        assertEquals(22L, values.comments());
        assertEquals(18L, values.reposts());
        assertEquals(84L, values.saves());
        assertEquals(new BigDecimal("14.36"), values.avgWatchSeconds());
        assertNull(values.profileVisits());
        assertNull(values.follows());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("views"));
        assertTrue(collected.note().contains("profile_visits"));
    }

    @Test
    void emptyAndNullInsightsProduceNullColumnsNeverZeros() {
        InsightsResponse empty = mapper.fromJson("{\"data\":[]}", InsightsResponse.class);
        CollectResult.Collected emptyResult = InstagramMetrics.mapResponse(
                PublicationFormat.INSTAGRAM_CAROUSEL, empty, null);
        assertEquals(MetricValues.empty(), emptyResult.values());
        assertNull(emptyResult.note());

        String missingValues = """
                {
                  "data": [
                    {"name": "views", "values": []},
                    {"name": "likes", "total_value": {}},
                    {"name": "comments", "values": [{"value": null}]},
                    {"name": "saved", "total_value": {"value": {"breakdown": 1}}}
                  ]
                }
                """;
        InsightsResponse parsed = mapper.fromJson(missingValues, InsightsResponse.class);
        CollectResult.Collected missingResult = InstagramMetrics.mapResponse(
                PublicationFormat.INSTAGRAM_REEL, parsed, null);
        assertEquals(MetricValues.empty(), missingResult.values());
        assertNull(missingResult.note());
    }

    @Test
    void parsesConfiguredMetricNamesTrimmingBlanksAndDuplicates() {
        assertEquals(
                List.of("views", "reach", "saved"),
                InstagramMetrics.parseMetricNames(" views , reach, , saved , views "));
        assertTrue(InstagramMetrics.parseMetricNames("  ").isEmpty());
        assertTrue(InstagramMetrics.parseMetricNames(null).isEmpty());
    }
}
