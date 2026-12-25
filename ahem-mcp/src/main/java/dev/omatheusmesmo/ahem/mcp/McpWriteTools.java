package dev.omatheusmesmo.ahem.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.MediaUploadTicketRequest;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.api.YouTubeNotice;
import dev.omatheusmesmo.ahem.kit.KitAccountBinding;
import dev.omatheusmesmo.ahem.kit.KitDescriptor;
import dev.omatheusmesmo.ahem.kit.KitPostDescriptor;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitPublicationDescriptor;
import dev.omatheusmesmo.ahem.kit.KitScanResult;
import dev.omatheusmesmo.ahem.kit.KitScanner;
import dev.omatheusmesmo.ahem.mcp.McpModels.ApplyCalendarResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarFindingSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.ItemInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitImportSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitImportedPublication;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitPostPreview;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitProblemSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitPublicationPreview;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitRefusal;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitScanSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitSkippedPublication;
import dev.omatheusmesmo.ahem.mcp.McpModels.MediaInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.SeriesSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.ShiftSeriesResult;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;

@ApplicationScoped
public class McpWriteTools {

    private static final String INSTANCE_ADMIN = "INSTANCE_ADMIN";
    private static final String KEEP_REFUSED = "Approved publications are not kept approved: MCP approval is disabled "
            + "or this key lacks the approver role. They are left SCHEDULED.";
    private static final String TAKE_BACK_REFUSED = "HTTP 403: this shift takes back the approval of %d "
            + "publication(s), which requires the approver role. Nothing was changed.";
    private static final String MEDIA_ARGUMENT = " Each entry of an item's media needs mediaAssetId, position and "
            + "role. The role is required: PRIMARY (the content to publish: images, video or PDF) or THUMBNAIL (the "
            + "cover image of a YouTube video or Short, or of an Instagram Reel: PNG or JPEG, at most one per item, "
            + "not for other formats).";

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpWriteTools(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Tool(name = "scan_kit", description = "Scan a content kit folder locally with KitScanner and report its parsed series, posts, publications, and validation problems without modifying the database. It does not read ahem.json: for composition findings use import_kit with dryRun=true. Publishing requires human approval. The path is read on the host of the MCP server, not on the agent's machine. Only the instance administrator may read the host's directories.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse scanKit(
            @ToolArg(description = "Kit directory path on the host of the MCP server.") String path) {
        return support.execute(() -> {
            String kitPath = support.requireNonBlank(path, "path");
            String auth = support.authorizationHeader();
            if (!INSTANCE_ADMIN.equals(support.call(() -> serverClient.me(auth)).instanceRole())) {
                return ToolResponse.error("scan_kit reads directories of the MCP server's host and is for the instance "
                        + "administrator. Scan with `ahem kit scan` on your own computer.");
            }
            if (!Files.isDirectory(Path.of(kitPath))) {
                return ToolResponse.error("No kit folder at " + kitPath + " on the host of the MCP server. scan_kit "
                        + "does not read the agent's machine: scan a folder there with `ahem kit scan`.");
            }
            try {
                KitScanResult result = KitScanner.scan(Path.of(kitPath));
                return support.ok(toScanSummary(kitPath, result.descriptor(), result.problems()));
            } catch (IOException failure) {
                throw new IllegalArgumentException("Failed to scan kit path: " + kitPath);
            }
        });
    }

    @Tool(name = "import_kit", description = "Import a content kit folder located under the server's configured kits root via POST /api/v1/kits/import-path. The path is read on the server, under its kits root, not on the agent's machine. Use dryRun=true to preview changes first. Imported publications stay DRAFT or SCHEDULED; publishing requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse importKit(
            @ToolArg(description = "Kit folder path relative to the server's kits root.") String path,
            @ToolArg(description = "Optional start date override (YYYY-MM-DD).", required = false) String startDate,
            @ToolArg(description = "When true, validate and report without writing (default false).", required = false, defaultValue = "false") boolean dryRun,
            @ToolArg(description = "Optional AI-generated disclosure flag override.", required = false) Boolean aiGenerated) {
        return support.execute(() -> {
            String kitPath = support.requireNonBlank(path, "path");
            LocalDate start = support.parseOptionalDate(startDate, "startDate");
            String auth = support.authorizationHeader();
            KitImportPathRequest request = new KitImportPathRequest(kitPath, start, dryRun, aiGenerated);
            try {
                KitImportResponse response = support.call(() -> serverClient.importKitPath(auth, request, dryRun));
                return support.ok(toImportSummary(dryRun, response));
            } catch (WebApplicationException failure) {
                KitRefusal refusal = support.refusal(failure, KitRefusal.class);
                if (refusal == null || refusal.findings() == null) {
                    throw failure;
                }
                return support.structured(true, refusal);
            }
        });
    }

    @Tool(name = "request_media_upload", description = "Prepare the upload of one local file (image, video or PDF) to Ahem, before create_publication. Give the file's name, its size in bytes and its SHA-256 (64 lower-case hex characters). When the answer has alreadyStored=true there is nothing to send: use asset.id as mediaAssetId. Otherwise send the file's raw bytes with ONE HTTP PUT to uploadUrl before expiresAt, for example: curl -fsS -T <file> -H 'Content-Type: application/octet-stream' '<uploadUrl>' (it streams the file from disk). The JSON answer of that PUT carries the id to use as mediaAssetId in create_publication. The URL works only for that exact file (size and SHA-256). Asking for it needs the editor role, and uploading publishes nothing. Treat the URL as a credential: do not print it for the user.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse requestMediaUpload(
            @ToolArg(description = "File name, for example teaser.mp4.") String filename,
            @ToolArg(description = "Exact size of the file in bytes.") long sizeBytes,
            @ToolArg(description = "SHA-256 of the file, 64 lower-case hex characters.") String sha256) {
        return support.execute(() -> {
            MediaUploadTicketRequest request = new MediaUploadTicketRequest(
                    support.requireNonBlank(filename, "filename"), sizeBytes,
                    support.requireNonBlank(sha256, "sha256"));
            String auth = support.authorizationHeader();
            return support.ok(support.call(() -> serverClient.requestMediaUpload(auth, request)));
        });
    }

    @Tool(name = "create_publication", description = "Create a new DRAFT or SCHEDULED publication for an account. Supported formats: X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_VIDEO, LINKEDIN_POST (text with optional images; optional media altText), INSTAGRAM_CAROUSEL, INSTAGRAM_REEL, INSTAGRAM_IMAGE (one image; optional item altText), YOUTUBE_SHORT, YOUTUBE_VIDEO. Text and media limits per format are in ahem://rules/calendar. Publishing requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse createPublication(
            @ToolArg(description = "Target connected account UUID.") String accountId,
            @ToolArg(description = "Publication format enum name.") String format,
            @ToolArg(description = "Optional parent post UUID.", required = false) String postId,
            @ToolArg(description = "Optional ISO-8601 timestamp with offset.", required = false) String scheduledAt,
            @ToolArg(description = "Optional AI-generated disclosure flag (default false).", required = false) Boolean aiGenerated,
            @ToolArg(description = "Optional YouTube Made for Kids declaration.", required = false) Boolean madeForKids,
            @ToolArg(description = "Publication items in position order." + MEDIA_ARGUMENT) List<ItemInput> items) {
        return support.execute(() -> {
            if (items == null || items.isEmpty()) {
                throw new IllegalArgumentException("items must not be empty");
            }
            for (ItemInput item : items) {
                support.validate(item);
            }
            UUID parsedAccountId = support.parseRequiredUuid(accountId, "accountId");
            UUID parsedPostId = support.parseOptionalUuid(postId, "postId");
            OffsetDateTime parsedScheduledAt = support.parseOptionalOffsetDateTime(scheduledAt, "scheduledAt");
            String fmt = support.requireNonBlank(format, "format");
            PublicationCreateRequest request = new PublicationCreateRequest(
                    parsedPostId,
                    parsedAccountId,
                    fmt,
                    parsedScheduledAt,
                    aiGenerated,
                    madeForKids,
                    toItemRequests(items));
            String auth = support.authorizationHeader();
            PublicationResponse created = support.call(() -> serverClient.createPublication(auth, request));
            return support.ok(support.toSummary(created, ZoneId.of("UTC")));
        });
    }

    @Tool(name = "update_publication", description = "Update a DRAFT or SCHEDULED publication using optimistic locking (expectedVersion). Any non-null field replaces the current value. Publishing requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse updatePublication(
            @ToolArg(description = "Publication UUID.") String id,
            @ToolArg(description = "Current publication version for If-Match optimistic locking.") long expectedVersion,
            @ToolArg(description = "Optional ISO-8601 timestamp with offset.", required = false) String scheduledAt,
            @ToolArg(description = "Optional AI-generated disclosure flag.", required = false) Boolean aiGenerated,
            @ToolArg(description = "Optional YouTube Made for Kids declaration.", required = false) Boolean madeForKids,
            @ToolArg(description = "Optional replacement items list."
                    + MEDIA_ARGUMENT, required = false) List<ItemInput> items) {
        return support.execute(() -> {
            UUID publicationId = support.parseRequiredUuid(id, "id");
            if (items != null) {
                for (ItemInput item : items) {
                    support.validate(item);
                }
            }
            OffsetDateTime parsedScheduledAt = support.parseOptionalOffsetDateTime(scheduledAt, "scheduledAt");
            PublicationUpdateRequest request = new PublicationUpdateRequest(
                    parsedScheduledAt,
                    aiGenerated,
                    madeForKids,
                    items == null ? null : toItemRequests(items));
            String auth = support.authorizationHeader();
            String ifMatch = "\"" + expectedVersion + "\"";
            PublicationResponse updated = support
                    .call(() -> serverClient.updatePublication(auth, publicationId, ifMatch, request));
            return support.ok(support.toSummary(updated, ZoneId.of("UTC")));
        });
    }

    @Tool(name = "create_series", description = "Create a content series. Needs the editor role and publishes nothing.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse createSeries(
            @ToolArg(description = "Series slug: lowercase letters, digits and hyphens.") String slug,
            @ToolArg(description = "Series title.") String title,
            @ToolArg(description = "Optional IANA time zone (default America/Sao_Paulo).", required = false) String timezone,
            @ToolArg(description = "Optional days of the week on which nothing of the series is published, MONDAY to SUNDAY.", required = false) List<String> quietWeekdays) {
        return support.execute(() -> {
            SeriesCreateRequest request = new SeriesCreateRequest(support.requireNonBlank(slug, "slug"),
                    support.requireNonBlank(title, "title"), support.blankToNull(timezone), quietWeekdays);
            String auth = support.authorizationHeader();
            return support.ok(SeriesSummary.of(support.call(() -> serverClient.createSeries(auth, request))));
        });
    }

    @Tool(name = "update_series", description = "Replace the quiet weekdays of a series: the days of the week, in the time zone of the series, on which nothing of it is published. An empty list removes them. It does not move publications: run validate_calendar afterwards. Only when the human asks.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse updateSeries(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "Days MONDAY to SUNDAY, or an empty list.") List<String> quietWeekdays) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            if (quietWeekdays == null) {
                throw new IllegalArgumentException("quietWeekdays is required");
            }
            String auth = support.authorizationHeader();
            SeriesUpdateRequest request = new SeriesUpdateRequest(quietWeekdays);
            return support.ok(SeriesSummary.of(support.call(() -> serverClient.updateSeries(auth, slug, request))));
        });
    }

    @Tool(name = "shift_series", description = "Move every publication of a series from a date on by a number of days, all or nothing, only when the human asks. Quiet weekdays are not counted and each publication keeps its time of day. First call without apply: it changes nothing and returns the plan with a confirmationHash. Show the human the full plan (old and new time and status after of every publication, the skipped ones and the findings, and the YouTube API ToS Sec 9.1 notice when present), and only after explicit confirmation call again with apply=true, the same arguments and that confirmationHash. Approved publications are left SCHEDULED, which takes their approval back and requires the approver role, unless keepApproved=true, ahem.mcp.allow-approval=true and the key has the approver role: then they stay approved, which is an approval, so the confirmation must cover it.", annotations = @Tool.Annotations(destructiveHint = true))
    public ToolResponse shiftSeries(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "First day to move (YYYY-MM-DD), in the time zone of the series.") String from,
            @ToolArg(description = "Days to move, negative to go back, never zero. Quiet weekdays are not counted.") int byDays,
            @ToolArg(description = "When true, apply the plan the human confirmed (default false).", required = false, defaultValue = "false") boolean apply,
            @ToolArg(description = "When true, keep approved publications approved (default false).", required = false, defaultValue = "false") boolean keepApproved,
            @ToolArg(description = "confirmationHash of the plan the human confirmed. Required with apply=true.", required = false) String confirmationHash) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            LocalDate start = support.parseRequiredDate(from, "from");
            String hash = apply ? support.requireNonBlank(confirmationHash, "confirmationHash") : null;
            String auth = support.authorizationHeader();
            boolean approver = (apply || (keepApproved && support.allowApproval()))
                    && support.call(() -> serverClient.me(auth)).roles().contains(McpApprovalTools.APPROVER_ROLE);
            boolean keep = keepApproved && approver && support.allowApproval();
            if (apply && !approver) {
                SeriesShiftRequest preview = new SeriesShiftRequest(start, byDays, false, false, null);
                int takenBack = support.call(() -> serverClient.shiftSeries(auth, slug, preview)).needsApproval()
                        .size();
                if (takenBack > 0) {
                    return ToolResponse.error(TAKE_BACK_REFUSED.formatted(takenBack));
                }
            }
            SeriesShiftRequest request = new SeriesShiftRequest(start, byDays, apply, keep, hash);
            SeriesShiftResponse shifted = support.call(() -> serverClient.shiftSeries(auth, slug, request));
            boolean keptOnYouTube = shifted.publications().stream()
                    .anyMatch(publication -> "youtube".equals(publication.network())
                            && "APPROVED".equals(publication.statusAfter()));
            return support.ok(new ShiftSeriesResult(shifted, keptOnYouTube ? YouTubeNotice.UPLOAD : null,
                    keepApproved && !keep ? KEEP_REFUSED : null));
        });
    }

    @Tool(name = "apply_calendar", description = "Apply default time slots from the active calendar policy to all unscheduled DRAFT publications of a series starting from startDate. Does not approve or publish anything.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse applyCalendar(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "Start date (YYYY-MM-DD).") String startDate) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            LocalDate start = support.parseRequiredDate(startDate, "startDate");
            String auth = support.authorizationHeader();
            ApplyDefaultSlotsResponse response = support.call(() -> serverClient.applyDefaultSlots(
                    auth,
                    slug,
                    new ApplyDefaultSlotsRequest(start)));
            return support.ok(new ApplyCalendarResult(slug, start, response.scheduled()));
        });
    }

    @Tool(name = "cancel_publication", description = "Cancel a DRAFT, SCHEDULED, or APPROVED publication so it will not be published. Requires editor role.", annotations = @Tool.Annotations(destructiveHint = true))
    public ToolResponse cancelPublication(
            @ToolArg(description = "Publication UUID.") String id) {
        return support.execute(() -> {
            UUID publicationId = support.parseRequiredUuid(id, "id");
            String auth = support.authorizationHeader();
            PublicationResponse cancelled = support.call(() -> serverClient.cancelPublication(auth, publicationId));
            return support.ok(support.toSummary(cancelled, ZoneId.of("UTC")));
        });
    }

    static List<PublicationItemRequest> toItemRequests(List<ItemInput> items) {
        List<PublicationItemRequest> out = new ArrayList<>();
        for (ItemInput item : items) {
            List<PublicationMediaRequest> media = new ArrayList<>();
            for (MediaInput ref : item.media()) {
                media.add(new PublicationMediaRequest(UUID.fromString(ref.mediaAssetId().trim()), ref.position(),
                        ref.role().trim(), ref.altText()));
            }
            out.add(new PublicationItemRequest(item.position(), item.title(), item.text(), media, item.altText()));
        }
        return out;
    }

    private KitScanSummary toScanSummary(String path, KitDescriptor descriptor, List<KitProblem> problems) {
        Map<String, String> accounts = new LinkedHashMap<>();
        for (KitAccountBinding binding : descriptor.accounts()) {
            accounts.put(binding.network(), binding.handle());
        }
        List<KitPostPreview> posts = new ArrayList<>();
        for (KitPostDescriptor post : descriptor.posts()) {
            List<KitPublicationPreview> pubs = new ArrayList<>();
            for (KitPublicationDescriptor pub : post.publications()) {
                String text = pub.items().isEmpty() ? null : pub.items().getFirst().text();
                int mediaCount = pub.items().stream().mapToInt(item -> item.media().size()).sum();
                pubs.add(new KitPublicationPreview(
                        pub.kitFolder(),
                        pub.format().name(),
                        pub.scheduledTime() == null ? null : pub.scheduledTime().toString(),
                        pub.aiGenerated(),
                        pub.madeForKids(),
                        pub.items().size(),
                        support.truncate(text).text(),
                        mediaCount));
            }
            posts.add(new KitPostPreview(
                    post.kitFolder(),
                    post.ordinal(),
                    post.slug(),
                    post.title(),
                    post.plannedDate(),
                    post.aiGenerated(),
                    pubs));
        }
        List<KitProblemSummary> problemSummaries = problems.stream()
                .map(p -> new KitProblemSummary(p.kind().name(), p.path(), p.message()))
                .toList();
        return new KitScanSummary(
                path,
                descriptor.series().slug(),
                descriptor.series().title(),
                descriptor.series().timezone(),
                descriptor.series().aiGenerated(),
                accounts,
                posts,
                problemSummaries);
    }

    private KitImportSummary toImportSummary(boolean dryRun, KitImportResponse response) {
        List<KitImportedPublication> created = response.created().stream()
                .map(item -> new KitImportedPublication(
                        item.publicationId(),
                        item.postKitFolder(),
                        item.publicationKitFolder(),
                        item.format(),
                        item.aiGenerated(),
                        item.madeForKids()))
                .toList();
        List<KitImportedPublication> updated = response.updated().stream()
                .map(item -> new KitImportedPublication(
                        item.publicationId(),
                        item.postKitFolder(),
                        item.publicationKitFolder(),
                        item.format(),
                        item.aiGenerated(),
                        item.madeForKids()))
                .toList();
        List<KitSkippedPublication> skipped = response.skipped().stream()
                .map(item -> new KitSkippedPublication(
                        item.publicationId(),
                        item.postKitFolder(),
                        item.publicationKitFolder(),
                        item.reason()))
                .toList();
        List<KitProblemSummary> problems = response.scanProblems().stream()
                .map(p -> new KitProblemSummary(p.kind(), p.path(), p.message()))
                .toList();
        List<CalendarFindingSummary> findings = response.calendarFindings().stream()
                .map(f -> new CalendarFindingSummary(
                        f.rule(),
                        f.severity(),
                        f.date(),
                        f.publicationIds(),
                        f.message()))
                .toList();
        return new KitImportSummary(dryRun, created, updated, skipped, problems, findings, support.approvalNote(),
                response.compositionFindings());
    }
}
