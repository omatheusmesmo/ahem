package dev.omatheusmesmo.ahem.mcp;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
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
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;

@ApplicationScoped
public class McpWriteTools {

    private static final String INSTANCE_ADMIN = "INSTANCE_ADMIN";

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpWriteTools(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Tool(name = "scan_kit", description = "Scan a content kit folder locally with KitScanner and report its parsed series, posts, publications, and validation problems without modifying the database. It does not read ahem.json: for composition findings use import_kit with dryRun=true. Publishing requires human approval. Only the instance administrator may read the host's directories.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse scanKit(
            @ToolArg(description = "Local filesystem path to the kit directory.") String path) {
        return support.execute(() -> {
            String kitPath = support.requireNonBlank(path, "path");
            String auth = support.authorizationHeader();
            if (!INSTANCE_ADMIN.equals(support.call(() -> serverClient.me(auth)).instanceRole())) {
                return ToolResponse.error("scan_kit reads directories of the MCP server's host and is for the instance "
                        + "administrator. Scan with `ahem kit scan` on your own computer.");
            }
            try {
                KitScanResult result = KitScanner.scan(Path.of(kitPath));
                return support.ok(toScanSummary(kitPath, result.descriptor(), result.problems()));
            } catch (IOException failure) {
                throw new IllegalArgumentException("Failed to scan kit path: " + kitPath);
            }
        });
    }

    @Tool(name = "import_kit", description = "Import a content kit folder located under the server's configured kits root via POST /api/v1/kits/import-path. Use dryRun=true to preview changes first. Imported publications stay DRAFT or SCHEDULED; publishing requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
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

    @Tool(name = "create_publication", description = "Create a new DRAFT or SCHEDULED publication for an account. Supported formats: X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_VIDEO, LINKEDIN_POST (text with optional images; optional media altText), INSTAGRAM_CAROUSEL, INSTAGRAM_REEL, INSTAGRAM_IMAGE (one image; optional item altText), YOUTUBE_SHORT, YOUTUBE_VIDEO. Text and media limits per format are in ahem://rules/calendar. Publishing requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse createPublication(
            @ToolArg(description = "Target connected account UUID.") String accountId,
            @ToolArg(description = "Publication format enum name.") String format,
            @ToolArg(description = "Optional parent post UUID.", required = false) String postId,
            @ToolArg(description = "Optional ISO-8601 timestamp with offset.", required = false) String scheduledAt,
            @ToolArg(description = "Optional AI-generated disclosure flag (default false).", required = false) Boolean aiGenerated,
            @ToolArg(description = "Optional YouTube Made for Kids declaration.", required = false) Boolean madeForKids,
            @ToolArg(description = "Publication items in position order.") List<ItemInput> items) {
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
            @ToolArg(description = "Optional replacement items list.", required = false) List<ItemInput> items) {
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

    @Tool(name = "schedule_publication", description = "Schedule a publication using either an explicit ISO-8601 offset timestamp (scheduledAt) or a local date-time (localDateTime) with optional IANA timezone. Publishing still requires human approval.", annotations = @Tool.Annotations(destructiveHint = false))
    public ToolResponse schedulePublication(
            @ToolArg(description = "Publication UUID.") String id,
            @ToolArg(description = "Optional ISO-8601 timestamp with offset.", required = false) String scheduledAt,
            @ToolArg(description = "Optional local date-time (YYYY-MM-DDTHH:MM).", required = false) String localDateTime,
            @ToolArg(description = "Optional IANA timezone for localDateTime.", required = false) String zone) {
        return support.execute(() -> {
            UUID publicationId = support.parseRequiredUuid(id, "id");
            OffsetDateTime explicit = support.parseOptionalOffsetDateTime(scheduledAt, "scheduledAt");
            LocalDateTime local = support.parseOptionalLocalDateTime(localDateTime, "localDateTime");
            if (explicit == null && local == null) {
                throw new IllegalArgumentException("Either scheduledAt or localDateTime must be provided");
            }
            String auth = support.authorizationHeader();
            PublicationScheduleRequest request = new PublicationScheduleRequest(
                    explicit,
                    local,
                    support.blankToNull(zone));
            PublicationResponse scheduled = support.call(() -> serverClient.schedulePublication(auth, publicationId, request));
            return support.ok(support.toSummary(scheduled, ZoneId.of("UTC")));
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
                        item.aiGenerated()))
                .toList();
        List<KitImportedPublication> updated = response.updated().stream()
                .map(item -> new KitImportedPublication(
                        item.publicationId(),
                        item.postKitFolder(),
                        item.publicationKitFolder(),
                        item.format(),
                        item.aiGenerated()))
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
