package dev.omatheusmesmo.ahem.application.metrics;

import java.util.List;

import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;

/**
 * Hand-written RFC 4180 CSV encoder for series metrics exports.
 * {@code saves_per_1000} is an Ahem-computed column rather than a native platform metric.
 */
public final class MetricsCsv {

    public static final String HEADER = "post,network,format,posted_at_brt,linkedin_format,impressions,likes,"
            + "comments,reposts,saves,profile_visits,follows,link_clicks,video_views,avg_watch_seconds,"
            + "saves_per_1000,notes";

    public static final String DERIVED_METRICS_DISCLOSURE = "Per-1,000 metrics (saves_per_1000 and other *Per1000 fields) "
            + "are Ahem-computed values, not native platform metrics.";

    private MetricsCsv() {
    }

    public static String format(List<SeriesMetricRowResponse> rows) {
        StringBuilder out = new StringBuilder();
        out.append(HEADER).append('\n');
        for (SeriesMetricRowResponse row : rows) {
            appendField(out, row.post());
            out.append(',');
            appendField(out, row.network());
            out.append(',');
            appendField(out, row.format());
            out.append(',');
            appendField(out, row.postedAtLocal());
            out.append(',');
            appendField(out, row.linkedinFormat());
            out.append(',');
            appendNumber(out, row.impressions());
            out.append(',');
            appendNumber(out, row.likes());
            out.append(',');
            appendNumber(out, row.comments());
            out.append(',');
            appendNumber(out, row.reposts());
            out.append(',');
            appendNumber(out, row.saves());
            out.append(',');
            appendNumber(out, row.profileVisits());
            out.append(',');
            appendNumber(out, row.follows());
            out.append(',');
            appendNumber(out, row.linkClicks());
            out.append(',');
            appendNumber(out, row.videoViews());
            out.append(',');
            appendDecimal(out, row.avgWatchSeconds());
            out.append(',');
            appendDecimal(out, row.savesPer1000());
            out.append(',');
            appendField(out, row.notes());
            out.append('\n');
        }
        return out.toString();
    }

    private static void appendNumber(StringBuilder out, Long value) {
        if (value != null) {
            out.append(value);
        }
    }

    private static void appendDecimal(StringBuilder out, Object value) {
        if (value != null) {
            out.append(value);
        }
    }

    static void appendField(StringBuilder out, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        boolean needsQuoting = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == ',' || ch == '"' || ch == '\n' || ch == '\r') {
                needsQuoting = true;
                break;
            }
        }
        if (!needsQuoting) {
            out.append(value);
            return;
        }
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"') {
                out.append("\"\"");
            } else {
                out.append(ch);
            }
        }
        out.append('"');
    }
}
