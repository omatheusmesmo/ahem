package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.cli.CliException;

@CommandDefinition(generateHelp = true, name = "metrics", description = "Inspect, collect, export and record publication metrics", groupCommands = {
        MetricsShowCommand.class, MetricsCsvCommand.class, MetricsCollectCommand.class, MetricsSetCommand.class })
public class MetricsCommand extends GroupCommand {

    static String requireSeries(String slug) throws CliException {
        if (slug == null || slug.isBlank()) {
            throw CliException.usage("Series slug is required");
        }
        return slug.trim();
    }

    static Map<String, Object> snapshotFields(MetricSnapshotResponse snapshot) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", snapshot.id().toString());
        fields.put("publicationId", snapshot.publicationId().toString());
        fields.put("capturedAt", snapshot.capturedAt().toString());
        fields.put("hoursAfterPublish", snapshot.hoursAfterPublish());
        fields.put("impressions", snapshot.impressions());
        fields.put("likes", snapshot.likes());
        fields.put("comments", snapshot.comments());
        fields.put("reposts", snapshot.reposts());
        fields.put("saves", snapshot.saves());
        fields.put("profileVisits", snapshot.profileVisits());
        fields.put("follows", snapshot.follows());
        fields.put("linkClicks", snapshot.linkClicks());
        fields.put("videoViews", snapshot.videoViews());
        fields.put("avgWatchSeconds", snapshot.avgWatchSeconds());
        fields.put("source", snapshot.source());
        fields.put("note", snapshot.note());
        return fields;
    }

    static Map<String, Object> rowFields(SeriesMetricRowResponse row) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("publicationId", row.publicationId().toString());
        fields.put("post", row.post());
        fields.put("network", row.network());
        fields.put("format", row.format());
        fields.put("postedAtLocal", row.postedAtLocal());
        fields.put("linkedinFormat", row.linkedinFormat());
        fields.put("impressions", row.impressions());
        fields.put("likes", row.likes());
        fields.put("comments", row.comments());
        fields.put("reposts", row.reposts());
        fields.put("saves", row.saves());
        fields.put("profileVisits", row.profileVisits());
        fields.put("follows", row.follows());
        fields.put("linkClicks", row.linkClicks());
        fields.put("videoViews", row.videoViews());
        fields.put("avgWatchSeconds", row.avgWatchSeconds());
        fields.put("savesPer1000", row.savesPer1000());
        fields.put("notes", row.notes());
        return fields;
    }

    static Map<String, Object> seriesMap(SeriesMetricsResponse response) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("series", response.series());
        fields.put("timezone", response.timezone());
        fields.put("checkpointHours", response.checkpointHours());
        fields.put("derivedMetricsDisclosure", response.derivedMetricsDisclosure());
        fields.put("rows", response.rows().stream().map(MetricsCommand::rowFields).toList());
        return fields;
    }
}
