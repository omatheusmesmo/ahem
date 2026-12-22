package dev.omatheusmesmo.ahem.application.web;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;

final class MetricsChartSvg {

    private static final int SVG_WIDTH = 680;
    private static final int LABEL_WIDTH = 150;
    private static final int VALUE_WIDTH = 70;
    private static final int BAR_AREA_WIDTH = SVG_WIDTH - LABEL_WIDTH - VALUE_WIDTH - 24;
    private static final int ROW_HEIGHT = 28;
    private static final int BAR_HEIGHT = 18;
    private static final int TOP_PADDING = 36;
    private static final int BOTTOM_PADDING = 12;

    private MetricsChartSvg() {
    }

    static String render(List<SeriesMetricRowResponse> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<SeriesMetricRowResponse> plotted = rows.stream()
                .filter(row -> row.impressions() != null && row.impressions() > 0L)
                .toList();
        if (plotted.isEmpty()) {
            return null;
        }

        long maxImpressions = plotted.stream()
                .mapToLong(SeriesMetricRowResponse::impressions)
                .max()
                .orElse(1L);

        Set<String> formats = new LinkedHashSet<>();
        for (SeriesMetricRowResponse row : plotted) {
            if (row.format() != null && !row.format().isBlank()) {
                formats.add(row.format());
            }
        }

        int height = TOP_PADDING + plotted.size() * ROW_HEIGHT + BOTTOM_PADDING;
        StringBuilder svg = new StringBuilder();
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
                .append(SVG_WIDTH).append(' ').append(height)
                .append("\" width=\"100%\" class=\"metrics-chart\" aria-hidden=\"true\" role=\"presentation\">");

        int legendX = 8;
        for (String format : formats) {
            String color = colorForFormat(format);
            svg.append("<rect x=\"").append(legendX).append("\" y=\"8\" width=\"12\" height=\"12\" rx=\"2\" fill=\"")
                    .append(color).append("\"/>");
            svg.append("<text x=\"").append(legendX + 16)
                    .append("\" y=\"18\" font-size=\"11\" fill=\"currentColor\">")
                    .append(escapeXml(format)).append("</text>");
            legendX += 24 + Math.max(40, format.length() * 7 + 12);
        }

        for (int i = 0; i < plotted.size(); i++) {
            SeriesMetricRowResponse row = plotted.get(i);
            int y = TOP_PADDING + i * ROW_HEIGHT;
            long impressions = row.impressions();
            int barWidth = Math.max(4, (int) Math.round((impressions * (double) BAR_AREA_WIDTH) / maxImpressions));
            String color = colorForFormat(row.format());
            String label = buildLabel(row, i + 1);

            svg.append("<text x=\"").append(LABEL_WIDTH - 8).append("\" y=\"").append(y + 13)
                    .append("\" text-anchor=\"end\" font-size=\"12\" fill=\"currentColor\">")
                    .append(escapeXml(label)).append("</text>");
            svg.append("<rect x=\"").append(LABEL_WIDTH).append("\" y=\"").append(y)
                    .append("\" width=\"").append(barWidth).append("\" height=\"").append(BAR_HEIGHT)
                    .append("\" rx=\"3\" fill=\"").append(color).append("\" data-format=\"")
                    .append(escapeXml(row.format() == null ? "other" : row.format())).append("\"/>");
            svg.append("<text x=\"").append(LABEL_WIDTH + barWidth + 8).append("\" y=\"").append(y + 13)
                    .append("\" font-size=\"12\" fill=\"currentColor\">")
                    .append(impressions).append("</text>");
        }

        svg.append("</svg>");
        return svg.toString();
    }

    private static String buildLabel(SeriesMetricRowResponse row, int fallbackIndex) {
        String post = row.post() == null || row.post().isBlank() ? "#" + fallbackIndex : row.post();
        String network = row.network() == null || row.network().isBlank() ? "" : " · " + row.network();
        String full = post + network;
        return full.length() > 20 ? full.substring(0, 20) : full;
    }

    private static String colorForFormat(String format) {
        if (format == null) {
            return "#5B4F60";
        }
        return switch (format) {
            case "carousel" -> "#EFA51C";
            case "video" -> "#0A66C2";
            case "thread" -> "#6B4E71";
            case "reel" -> "#C13584";
            case "image" -> "#C97B0E";
            case "post" -> "#3F7D3A";
            case "short" -> "#B4233F";
            case "long" -> "#2E7D6F";
            default -> "#5B4F60";
        };
    }

    private static String escapeXml(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(ch);
            }
        }
        return out.toString();
    }
}
