package dev.omatheusmesmo.ahem.mcp;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.api.CalendarDayResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.mcp.McpModels.AccountSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarDaySummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarEntry;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarFindingSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarValidationResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationDetailResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationPageResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationReviewResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.SeriesSummary;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;

@ApplicationScoped
public class McpReadTools {

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpReadTools(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Tool(name = "whoami", description = "Show the user your credential belongs to, the instance role, the role ceiling and the roles the credential carries. Read only.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse whoami() {
        return support.execute(() -> {
            String auth = support.authorizationHeader();
            return support.ok(support.call(() -> serverClient.me(auth)));
        });
    }

    @Tool(name = "list_accounts", description = "List connected social accounts and their token health, expiry timestamps, daily quota usage, and permission hints. Use this first to pick accountId values and check for accounts needing re-authorization. Never returns tokens or secrets. Publishing requires human approval.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse listAccounts(
            @ToolArg(description = "Zero-based page index (default 0).", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size between 1 and 100 (default 20).", required = false, defaultValue = "20") int size) {
        return support.execute(() -> {
            support.requireValidPage(page, size);
            String auth = support.authorizationHeader();
            List<AccountSummary> accounts = support.call(() -> serverClient.accountHealth(auth, page, size)).stream()
                    .map(McpReadTools::toAccountSummary)
                    .toList();
            return support.ok(accounts);
        });
    }

    @Tool(name = "list_series", description = "List content series with their id, slug, title, and IANA timezone. Use the slug with get_calendar, validate_calendar, apply_calendar, and list_publications. Publishing requires human approval.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse listSeries(
            @ToolArg(description = "Zero-based page index (default 0).", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size between 1 and 100 (default 20).", required = false, defaultValue = "20") int size) {
        return support.execute(() -> {
            support.requireValidPage(page, size);
            String auth = support.authorizationHeader();
            List<SeriesSummary> series = support.call(() -> serverClient.listSeries(auth, page, size)).stream()
                    .map(s -> new SeriesSummary(s.id(), s.slug(), s.title(), s.timezone()))
                    .toList();
            return support.ok(series);
        });
    }

    @Tool(name = "get_calendar", description = "Fetch a series calendar grouped by local day together with rule findings. Call this after importing a kit or scheduling to verify spacing and limits before asking a human to approve.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse getCalendar(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "Optional inclusive start date (YYYY-MM-DD).", required = false) String from,
            @ToolArg(description = "Optional inclusive end date (YYYY-MM-DD).", required = false) String to) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            LocalDate fromDate = support.parseOptionalDate(from, "from");
            LocalDate toDate = support.parseOptionalDate(to, "to");
            String auth = support.authorizationHeader();
            SeriesResponse seriesInfo = support.call(() -> serverClient.getSeries(auth, slug));
            ZoneId zone = parseZone(seriesInfo.timezone());
            CalendarResponse calendar = support.call(() -> serverClient.calendar(auth, slug, fromDate, toDate));

            Set<UUID> ids = new LinkedHashSet<>();
            for (CalendarDayResponse day : calendar.days()) {
                ids.addAll(day.publicationIds());
            }
            Map<UUID, PublicationResponse> byId = new LinkedHashMap<>();
            for (UUID id : ids) {
                byId.put(id, support.call(() -> serverClient.getPublication(auth, id)));
            }
            List<CalendarDaySummary> days = new ArrayList<>();
            for (CalendarDayResponse day : calendar.days()) {
                List<CalendarEntry> entries = day.publicationIds().stream()
                        .map(byId::get)
                        .filter(pub -> pub != null)
                        .map(pub -> new CalendarEntry(
                                pub.id(),
                                pub.format(),
                                pub.status(),
                                support.formatLocal(pub.scheduledAt(), zone),
                                pub.aiGenerated(),
                                support.truncate(firstText(pub)).text()))
                        .toList();
                days.add(new CalendarDaySummary(day.date(), entries));
            }
            return support.ok(new CalendarResult(slug, zone.getId(), days, toFindings(calendar.findings())));
        });
    }

    @Tool(name = "validate_calendar", description = "Run the active calendar rules against a series and return ERROR, WARNING, and INFO findings without modifying data. Read ahem://rules/calendar to inspect active thresholds.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse validateCalendar(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "Optional inclusive start date (YYYY-MM-DD).", required = false) String from,
            @ToolArg(description = "Optional inclusive end date (YYYY-MM-DD).", required = false) String to) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            LocalDate fromDate = support.parseOptionalDate(from, "from");
            LocalDate toDate = support.parseOptionalDate(to, "to");
            String auth = support.authorizationHeader();
            List<CalendarFindingSummary> findings = toFindings(
                    support.call(() -> serverClient.validateCalendar(auth, slug, fromDate, toDate)));
            int errors = (int) findings.stream().filter(f -> "ERROR".equals(f.severity())).count();
            int warnings = (int) findings.stream().filter(f -> "WARNING".equals(f.severity())).count();
            int infos = (int) findings.stream().filter(f -> "INFO".equals(f.severity())).count();
            return support.ok(new CalendarValidationResult(slug, errors, warnings, infos, findings));
        });
    }

    @Tool(name = "list_publications", description = "List publications filtered by status, network, accountId, series slug, and timestamp range. Returns compact summaries with truncated text previews; call get_publication for the full text and confirmationHash of one, or review_publications for a whole series.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse listPublications(
            @ToolArg(description = "Optional status (DRAFT, SCHEDULED, APPROVED, PUBLISHING, PUBLISHED, FAILED, NEEDS_ATTENTION, CANCELLED).", required = false) String status,
            @ToolArg(description = "Optional network (X, LINKEDIN, INSTAGRAM, YOUTUBE).", required = false) String network,
            @ToolArg(description = "Optional account UUID.", required = false) String accountId,
            @ToolArg(description = "Optional series slug.", required = false) String series,
            @ToolArg(description = "Optional inclusive start timestamp (ISO-8601 with offset).", required = false) String from,
            @ToolArg(description = "Optional inclusive end timestamp (ISO-8601 with offset).", required = false) String to,
            @ToolArg(description = "Optional keyset cursor from previous page.", required = false) String cursor,
            @ToolArg(description = "Page size between 1 and 100 (default 20).", required = false, defaultValue = "20") int size) {
        return support.execute(() -> {
            FoundPage found = search(status, network, accountId, series, from, to, cursor, size, null);
            List<PublicationSummary> items = found.page().items().stream()
                    .map(pub -> support.toSummary(pub, found.zone()))
                    .toList();
            return support.ok(new PublicationPageResult(items, found.page().nextCursor()));
        });
    }

    @Tool(name = "review_publications", description = "Read many publications for review in one call, for example a whole series: each item is what get_publication returns (untruncated text, media references with roles, schedule, steps, allowed next actions, confirmationHash and YouTube notices). Takes the filters of list_publications, at most 20 per page; follow nextCursor. Show each preview to the human. This tool approves nothing: approval stays one call per publication, with the confirmationHash of the version the human saw.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse reviewPublications(
            @ToolArg(description = "Optional status (DRAFT, SCHEDULED, APPROVED, PUBLISHING, PUBLISHED, FAILED, NEEDS_ATTENTION, CANCELLED).", required = false) String status,
            @ToolArg(description = "Optional network (X, LINKEDIN, INSTAGRAM, YOUTUBE).", required = false) String network,
            @ToolArg(description = "Optional account UUID.", required = false) String accountId,
            @ToolArg(description = "Optional series slug.", required = false) String series,
            @ToolArg(description = "Optional inclusive start timestamp (ISO-8601 with offset).", required = false) String from,
            @ToolArg(description = "Optional inclusive end timestamp (ISO-8601 with offset).", required = false) String to,
            @ToolArg(description = "Optional keyset cursor from previous page.", required = false) String cursor,
            @ToolArg(description = "Page size between 1 and 20 (default 20).", required = false, defaultValue = "20") int size) {
        return support.execute(() -> {
            FoundPage found = search(status, network, accountId, series, from, to, cursor, size, "review");
            List<PublicationDetailResult> items = found.page().items().stream()
                    .map(pub -> support.toDetail(pub, found.zone()))
                    .toList();
            return support.ok(new PublicationReviewResult(items, found.page().nextCursor()));
        });
    }

    private FoundPage search(String status, String network, String accountId, String series, String from, String to,
            String cursor, int size, String view) {
        support.requireValidPage(0, size);
        String auth = support.authorizationHeader();
        UUID parsedAccountId = support.parseOptionalUuid(accountId, "accountId");
        String seriesSlug = support.blankToNull(series);
        ZoneId zone = seriesSlug == null ? ZoneId.of("UTC")
                : parseZone(support.call(() -> serverClient.getSeries(auth, seriesSlug)).timezone());
        PublicationPageResponse page = support.call(() -> serverClient.listPublications(
                auth,
                support.blankToNull(status),
                support.blankToNull(network),
                parsedAccountId,
                seriesSlug,
                support.blankToNull(from),
                support.blankToNull(to),
                support.blankToNull(cursor),
                size,
                view));
        return new FoundPage(page, zone);
    }

    private record FoundPage(PublicationPageResponse page, ZoneId zone) {
    }

    @Tool(name = "get_publication", description = "Fetch full details of one publication, including untruncated item text, media references, steps, allowed next actions, a content-bound confirmationHash, and the YouTube API ToS Sec 9.1 notice when applicable.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse getPublication(
            @ToolArg(description = "Publication UUID.") String id) {
        return support.execute(() -> {
            UUID publicationId = support.parseRequiredUuid(id, "id");
            String auth = support.authorizationHeader();
            PublicationResponse publication = support.call(() -> serverClient.getPublication(auth, publicationId));
            return support.ok(support.toDetail(publication, ZoneId.of("UTC")));
        });
    }

    @Tool(name = "get_metrics", description = "Fetch collected and manual metrics either for a series summary at its main checkpoint or for one publication's snapshot history. Pass exactly one of series or publicationId. Derived per-1,000 fields are explicitly labeled as Ahem-computed.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse getMetrics(
            @ToolArg(description = "Optional series slug to fetch aggregated series metrics.", required = false) String series,
            @ToolArg(description = "Optional publication UUID to fetch individual metric snapshots.", required = false) String publicationId) {
        return support.execute(() -> {
            String slug = support.blankToNull(series);
            String pubRaw = support.blankToNull(publicationId);
            if ((slug == null) == (pubRaw == null)) {
                throw new IllegalArgumentException("Provide exactly one of series or publicationId");
            }
            String auth = support.authorizationHeader();
            if (slug != null) {
                return support.ok(support.call(() -> serverClient.seriesMetrics(auth, slug)));
            }
            UUID parsedId = support.parseRequiredUuid(pubRaw, "publicationId");
            return support.ok(support.call(() -> serverClient.publicationMetrics(auth, parsedId)));
        });
    }

    @Tool(name = "list_manual_tasks", description = "List manual follow-up tasks (such as enabling an Instagram AI label or resolving a NEEDS_ATTENTION publication), optionally filtered by status and series slug.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse listManualTasks(
            @ToolArg(description = "Optional task status (OPEN, DONE, DISMISSED).", required = false) String status,
            @ToolArg(description = "Optional series slug filter.", required = false) String series,
            @ToolArg(description = "Zero-based page index (default 0).", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size between 1 and 100 (default 50).", required = false, defaultValue = "50") int size) {
        return support.execute(() -> {
            support.requireValidPage(page, size);
            String auth = support.authorizationHeader();
            return support.ok(support.call(() -> serverClient.listTasks(
                    auth,
                    support.blankToNull(status),
                    support.blankToNull(series),
                    page,
                    size)));
        });
    }

    @Tool(name = "get_agenda", description = "Fetch a human-friendly publishing agenda for a series grouped by local day, including open manual tasks for each publication.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse getAgenda(
            @ToolArg(description = "Series slug.") String series,
            @ToolArg(description = "Optional language code (pt or en).", required = false) String lang) {
        return support.execute(() -> {
            String slug = support.requireNonBlank(series, "series");
            String auth = support.authorizationHeader();
            return support.ok(support.call(() -> serverClient.agenda(auth, slug, support.blankToNull(lang))));
        });
    }

    @Tool(name = "list_audit_events", description = "List recent security audit events (admin role required). Returns timestamps, actors, actions, targets, outcomes and client addresses; never includes secrets or post text.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse listAuditEvents(
            @ToolArg(description = "Zero-based page index (default 0).", required = false, defaultValue = "0") int page,
            @ToolArg(description = "Page size between 1 and 100 (default 20).", required = false, defaultValue = "20") int size) {
        return support.execute(() -> {
            support.requireValidPage(page, size);
            String auth = support.authorizationHeader();
            List<AuditEventResponse> events = support.call(() -> serverClient.listAuditEvents(auth, page, size));
            return support.ok(events);
        });
    }

    @Tool(name = "get_lockdown_status", description = "Report whether the instance is locked down, which pauses all publishing. Read only: an agent can neither enter nor lift a lock down. While it is active, tell the human instead of retrying.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse getLockdownStatus() {
        return support.execute(() -> support.ok(serverClient.lockdown(support.authorizationHeader())));
    }

    private static AccountSummary toAccountSummary(AccountHealthResponse account) {
        return new AccountSummary(
                account.accountId(),
                account.network(),
                account.handle(),
                account.status(),
                account.healthStatus(),
                account.accessTokenExpiresAt(),
                account.refreshTokenExpiresAt(),
                account.reauthRequiredBy(),
                account.publishingQuotaUsed(),
                account.publishingQuotaLimit(),
                account.permissionHint());
    }

    private static List<CalendarFindingSummary> toFindings(List<CalendarFindingResponse> findings) {
        if (findings == null) {
            return List.of();
        }
        return findings.stream()
                .map(f -> new CalendarFindingSummary(
                        f.rule(),
                        f.severity(),
                        f.date(),
                        f.publicationIds(),
                        f.message()))
                .toList();
    }

    private static String firstText(PublicationResponse pub) {
        if (pub.items() == null || pub.items().isEmpty()) {
            return "";
        }
        PublicationItemResponse first = pub.items().getFirst();
        return first.text() == null ? "" : first.text();
    }

    private static ZoneId parseZone(String id) {
        return id == null || id.isBlank() ? ZoneId.of("UTC") : ZoneId.of(id);
    }
}
