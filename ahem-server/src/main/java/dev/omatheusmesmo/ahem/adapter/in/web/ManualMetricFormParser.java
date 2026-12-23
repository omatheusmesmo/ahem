package dev.omatheusmesmo.ahem.adapter.in.web;

import java.math.BigDecimal;

import dev.omatheusmesmo.ahem.domain.MetricValues;

final class ManualMetricFormParser {

    private ManualMetricFormParser() {
    }

    static ParsedManualMetrics parse(
            String impressions,
            String likes,
            String comments,
            String reposts,
            String saves,
            String profileVisits,
            String follows,
            String linkClicks,
            String videoViews,
            String avgWatchSeconds,
            String note) {
        Long impressionsVal = parseNonNegativeLong(impressions, "impressions");
        Long likesVal = parseNonNegativeLong(likes, "likes");
        Long commentsVal = parseNonNegativeLong(comments, "comments");
        Long repostsVal = parseNonNegativeLong(reposts, "reposts");
        Long savesVal = parseNonNegativeLong(saves, "saves");
        Long profileVisitsVal = parseNonNegativeLong(profileVisits, "profileVisits");
        Long followsVal = parseNonNegativeLong(follows, "follows");
        Long linkClicksVal = parseNonNegativeLong(linkClicks, "linkClicks");
        Long videoViewsVal = parseNonNegativeLong(videoViews, "videoViews");
        BigDecimal avgWatchVal = parseNonNegativeDecimal(avgWatchSeconds, "avgWatchSeconds");
        String normalizedNote = note == null || note.isBlank() ? null : note.strip();

        boolean allEmpty = impressionsVal == null
                && likesVal == null
                && commentsVal == null
                && repostsVal == null
                && savesVal == null
                && profileVisitsVal == null
                && followsVal == null
                && linkClicksVal == null
                && videoViewsVal == null
                && avgWatchVal == null
                && normalizedNote == null;
        if (allEmpty) {
            throw new InvalidMetric("impressions", "Enter at least one metric value or a note.");
        }

        MetricValues values = new MetricValues(
                impressionsVal,
                likesVal,
                commentsVal,
                repostsVal,
                savesVal,
                profileVisitsVal,
                followsVal,
                linkClicksVal,
                videoViewsVal,
                avgWatchVal);
        return new ParsedManualMetrics(values, normalizedNote);
    }

    private static Long parseNonNegativeLong(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.strip();
        try {
            long value = Long.parseLong(trimmed);
            if (value < 0L) {
                throw new InvalidMetric(field, field + " must be a non-negative integer.");
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new InvalidMetric(field, field + " must be a non-negative integer.");
        }
    }

    private static BigDecimal parseNonNegativeDecimal(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.strip();
        try {
            BigDecimal value = new BigDecimal(trimmed);
            if (value.signum() < 0) {
                throw new InvalidMetric(field, field + " must not be negative.");
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new InvalidMetric(field, field + " must be a valid non-negative number.");
        }
    }

    static String fieldOf(RuntimeException refusal) {
        return refusal instanceof InvalidMetric metric ? metric.field : null;
    }

    static final class InvalidMetric extends IllegalArgumentException {

        private final String field;

        InvalidMetric(String field, String message) {
            super(message);
            this.field = field;
        }
    }

    record ParsedManualMetrics(MetricValues values, String note) {
    }
}
