package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAnalyticsReportParser.AnalyticsReport;

class YouTubeAnalyticsReportParserTest {

    @Test
    void parsesMixedTypeAnalyticsReport() {
        String json = """
                {
                  "kind": "youtubeAnalytics#resultTable",
                  "columnHeaders": [
                    {"name": "views", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "averageViewDuration", "columnType": "METRIC", "dataType": "FLOAT"},
                    {"name": "likes", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "comments", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "shares", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "subscribersGained", "columnType": "METRIC", "dataType": "INTEGER"}
                  ],
                  "rows": [
                    [1500, 42.5, "80", 12, 9, 4]
                  ]
                }
                """;

        AnalyticsReport report = YouTubeAnalyticsReportParser.parse(json);

        assertEquals(1500L, report.views());
        assertEquals(new BigDecimal("42.50"), report.averageViewDuration());
        assertEquals(80L, report.likes());
        assertEquals(12L, report.comments());
        assertEquals(9L, report.shares());
        assertEquals(4L, report.subscribersGained());
    }

    @Test
    void returnsEmptyReportWhenRowsMissingOrEmpty() {
        String json = """
                {
                  "columnHeaders": [
                    {"name": "views", "columnType": "METRIC", "dataType": "INTEGER"}
                  ],
                  "rows": []
                }
                """;

        AnalyticsReport report = YouTubeAnalyticsReportParser.parse(json);

        assertNull(report.views());
        assertNull(report.averageViewDuration());
        assertNull(report.likes());
        assertNull(report.comments());
        assertNull(report.shares());
        assertNull(report.subscribersGained());
    }

    @Test
    void ignoresNullAndNegativeCells() {
        String json = """
                {
                  "columnHeaders": [
                    {"name": "views", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "averageViewDuration", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "shares", "columnType": "METRIC", "dataType": "INTEGER"},
                    {"name": "subscribersGained", "columnType": "METRIC", "dataType": "INTEGER"}
                  ],
                  "rows": [
                    [null, -5, 7, 2]
                  ]
                }
                """;

        AnalyticsReport report = YouTubeAnalyticsReportParser.parse(json);

        assertNull(report.views());
        assertNull(report.averageViewDuration());
        assertEquals(7L, report.shares());
        assertEquals(2L, report.subscribersGained());
    }
}
