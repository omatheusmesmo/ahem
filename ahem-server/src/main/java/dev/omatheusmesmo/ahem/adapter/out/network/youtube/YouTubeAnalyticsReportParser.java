package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

final class YouTubeAnalyticsReportParser {

    private static final int WATCH_SECONDS_SCALE = 2;

    private YouTubeAnalyticsReportParser() {
    }

    static AnalyticsReport parse(String json) {
        if (json == null || json.isBlank()) {
            return AnalyticsReport.empty();
        }
        JqValue root = JqValues.parse(json);
        JqValue headersNode = root.getField("columnHeaders");
        JqValue rowsNode = root.getField("rows");
        if (!headersNode.isArray() || headersNode.isEmpty() || !rowsNode.isArray() || rowsNode.isEmpty()) {
            return AnalyticsReport.empty();
        }

        Map<String, Integer> columnIndex = new HashMap<>();
        List<JqValue> headers = headersNode.asList();
        for (int index = 0; index < headers.size(); index++) {
            JqValue name = headers.get(index).getField("name");
            if (!name.isNull() && !name.asText().isBlank()) {
                columnIndex.put(name.asText(), index);
            }
        }

        JqValue firstRow = rowsNode.getElement(0);
        if (!firstRow.isArray()) {
            return AnalyticsReport.empty();
        }
        List<JqValue> cells = firstRow.asList();
        return new AnalyticsReport(
                longAt(cells, columnIndex, "views"),
                decimalAt(cells, columnIndex, "averageViewDuration"),
                longAt(cells, columnIndex, "likes"),
                longAt(cells, columnIndex, "comments"),
                longAt(cells, columnIndex, "shares"),
                longAt(cells, columnIndex, "subscribersGained"));
    }

    private static Long longAt(List<JqValue> cells, Map<String, Integer> columnIndex, String column) {
        BigDecimal value = decimalAt(cells, columnIndex, column);
        if (value == null) {
            return null;
        }
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static BigDecimal decimalAt(List<JqValue> cells, Map<String, Integer> columnIndex, String column) {
        Integer index = columnIndex.get(column);
        if (index == null || index < 0 || index >= cells.size()) {
            return null;
        }
        JqValue cell = cells.get(index);
        if (cell == null || cell.isNull()) {
            return null;
        }
        String text = cell.asText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(text.trim());
            if (parsed.signum() < 0) {
                return null;
            }
            return parsed.setScale(WATCH_SECONDS_SCALE, RoundingMode.HALF_UP);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    record AnalyticsReport(
            Long views,
            BigDecimal averageViewDuration,
            Long likes,
            Long comments,
            Long shares,
            Long subscribersGained) {

        static AnalyticsReport empty() {
            return new AnalyticsReport(null, null, null, null, null, null);
        }
    }
}
