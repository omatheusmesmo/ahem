package dev.omatheusmesmo.ahem.cli.command;

import java.math.BigDecimal;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.ManualMetricsRequest;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "set", description = "Record manual metric values for a publication")
public class MetricsSetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Publication id")
    String id;

    @Option(name = "hours", description = "Hours after publish checkpoint (optional)")
    String hours;

    @Option(name = "impressions", description = "Impressions count")
    String impressions;

    @Option(name = "likes", description = "Likes count")
    String likes;

    @Option(name = "comments", description = "Comments count")
    String comments;

    @Option(name = "reposts", description = "Reposts count")
    String reposts;

    @Option(name = "saves", description = "Saves count")
    String saves;

    @Option(name = "profile-visits", description = "Profile visits count")
    String profileVisits;

    @Option(name = "follows", description = "Follows count")
    String follows;

    @Option(name = "link-clicks", description = "Link clicks count")
    String linkClicks;

    @Option(name = "video-views", description = "Video views count")
    String videoViews;

    @Option(name = "avg-watch-seconds", description = "Average watch time in seconds")
    String avgWatchSeconds;

    @Option(name = "note", description = "Free-form note for the snapshot")
    String note;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        Integer parsedHours = parseOptionalInt(hours, "--hours");
        Long parsedImpressions = parseOptionalLong(impressions, "--impressions");
        Long parsedLikes = parseOptionalLong(likes, "--likes");
        Long parsedComments = parseOptionalLong(comments, "--comments");
        Long parsedReposts = parseOptionalLong(reposts, "--reposts");
        Long parsedSaves = parseOptionalLong(saves, "--saves");
        Long parsedProfileVisits = parseOptionalLong(profileVisits, "--profile-visits");
        Long parsedFollows = parseOptionalLong(follows, "--follows");
        Long parsedLinkClicks = parseOptionalLong(linkClicks, "--link-clicks");
        Long parsedVideoViews = parseOptionalLong(videoViews, "--video-views");
        BigDecimal parsedAvgWatch = parseOptionalDecimal(avgWatchSeconds, "--avg-watch-seconds");
        String parsedNote = (note == null || note.isBlank()) ? null : note;

        if (parsedImpressions == null && parsedLikes == null && parsedComments == null && parsedReposts == null
                && parsedSaves == null && parsedProfileVisits == null && parsedFollows == null
                && parsedLinkClicks == null && parsedVideoViews == null && parsedAvgWatch == null
                && parsedNote == null) {
            throw CliException.usage("Provide at least one metric option or --note");
        }

        ManualMetricsRequest request = new ManualMetricsRequest(
                parsedHours,
                parsedImpressions,
                parsedLikes,
                parsedComments,
                parsedReposts,
                parsedSaves,
                parsedProfileVisits,
                parsedFollows,
                parsedLinkClicks,
                parsedVideoViews,
                parsedAvgWatch,
                parsedNote);
        MetricSnapshotResponse saved = session.api().call(session.settings(),
                (api, auth) -> api.setManualMetrics(auth, publicationId, request));
        session.output().print(MetricsCommand.snapshotFields(saved));
    }

    private static Integer parseOptionalInt(String raw, String flag) throws CliException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 0) {
                throw CliException.usage(flag + " must not be negative");
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw CliException.usage(flag + " must be a non-negative integer");
        }
    }

    private static Long parseOptionalLong(String raw, String flag) throws CliException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw.trim());
            if (value < 0L) {
                throw CliException.usage(flag + " must not be negative");
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw CliException.usage(flag + " must be a non-negative integer");
        }
    }

    private static BigDecimal parseOptionalDecimal(String raw, String flag) throws CliException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(raw.trim());
            if (value.signum() < 0) {
                throw CliException.usage(flag + " must not be negative");
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw CliException.usage(flag + " must be a non-negative number");
        }
    }
}
