package dev.omatheusmesmo.ahem.mcp;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import io.quarkiverse.mcp.server.ToolManager;
import io.quarkiverse.mcp.server.ToolManager.ToolAnnotations;
import io.quarkiverse.mcp.server.ToolManager.ToolArguments;
import io.quarkiverse.mcp.server.ToolManager.ToolDefinition;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.runtime.StartupEvent;

/**
 * {@code schedule_publication} is registered programmatically, not with {@code @Tool}, because its description
 * and arguments depend on {@code ahem.mcp.allow-approval}: with the option off the tool offers no approval at all.
 */
@ApplicationScoped
public class McpScheduleTool {

    static final String SCHEDULE_TOOL_NAME = "schedule_publication";

    private static final String SCHEDULE = "Schedule a publication using either an explicit ISO-8601 offset timestamp (scheduledAt) or a local date-time (localDateTime) with optional IANA timezone.";
    private static final String SCHEDULE_ONLY = SCHEDULE
            + " Never approves, whatever the role of the key: publishing still requires human approval.";
    private static final String SCHEDULE_OR_APPROVE = SCHEDULE
            + " Without approve=true it never approves, whatever the role of the key. With approve=true it schedules and approves in one step: first call get_publication, show the human the full preview (and the YouTube API ToS Sec 9.1 notice when applicable) together with the new date, time and time zone, and only after explicit confirmation of both pass approve=true with the returned confirmationHash. Approving requires the approver role, otherwise nothing is scheduled. An APPROVED publication is moved only this way: its approval is renewed at the new time, and a refusal leaves it approved at the old one.";

    private static final String APPROVAL_DISABLED = "MCP approval is disabled, so nothing was scheduled. Call again without approve and ask a human to approve in the CLI or web UI, or set ahem.mcp.allow-approval=true.";
    private static final String APPROVAL_FORBIDDEN = "HTTP 403: approving requires the approver role. Nothing was scheduled or approved.";

    private final AhemServerClient serverClient;
    private final McpSupport support;
    private final McpApprovalTools approvalTools;
    private final ToolManager toolManager;

    McpScheduleTool(@RestClient AhemServerClient serverClient, McpSupport support, McpApprovalTools approvalTools,
            ToolManager toolManager) {
        this.serverClient = serverClient;
        this.support = support;
        this.approvalTools = approvalTools;
        this.toolManager = toolManager;
    }

    void register(@Observes StartupEvent started) {
        boolean approvalOffered = support.allowApproval();
        ToolDefinition tool = toolManager.newTool(SCHEDULE_TOOL_NAME)
                .setDescription(approvalOffered ? SCHEDULE_OR_APPROVE : SCHEDULE_ONLY)
                .setAnnotations(new ToolAnnotations(null, false, approvalOffered, false, true))
                .addArgument("id", "Publication UUID.", true, String.class)
                .addArgument("scheduledAt", "Optional ISO-8601 timestamp with offset.", false, String.class)
                .addArgument("localDateTime", "Optional local date-time (YYYY-MM-DDTHH:MM).", false, String.class)
                .addArgument("zone", "Optional IANA timezone for localDateTime.", false, String.class);
        if (approvalOffered) {
            tool.addArgument("approve",
                    "When true, also approve after the human confirmed the preview and the new time. Requires confirmationHash and the approver role (default false).",
                    false, Boolean.class)
                    .addArgument("confirmationHash",
                            "Content-bound confirmationHash returned by get_publication after human review. Required with approve=true.",
                            false, String.class);
        }
        tool.setHandler(this::schedule).register();
    }

    private ToolResponse schedule(ToolArguments arguments) {
        return support.execute(() -> {
            Map<String, Object> args = arguments.args();
            UUID publicationId = support.parseRequiredUuid(text(args, "id"), "id");
            OffsetDateTime explicit = support.parseOptionalOffsetDateTime(text(args, "scheduledAt"), "scheduledAt");
            LocalDateTime local = support.parseOptionalLocalDateTime(text(args, "localDateTime"), "localDateTime");
            if (explicit == null && local == null) {
                throw new IllegalArgumentException("Either scheduledAt or localDateTime must be provided");
            }
            String zone = support.blankToNull(text(args, "zone"));
            boolean approve = flag(args, "approve");
            if (approve && !support.allowApproval()) {
                return ToolResponse.error(APPROVAL_DISABLED);
            }
            String auth = support.authorizationHeader();
            Long reviewedVersion = null;
            if (approve) {
                String suppliedHash = support.requireNonBlank(text(args, "confirmationHash"), "confirmationHash");
                Optional<PublicationResponse> confirmed = approvalTools.confirmedPublication(auth, publicationId,
                        suppliedHash);
                if (confirmed.isEmpty()) {
                    return McpApprovalTools.staleConfirmation();
                }
                reviewedVersion = confirmed.get().version();
            }
            PublicationScheduleRequest request = new PublicationScheduleRequest(explicit, local, zone,
                    approve ? Boolean.TRUE : null, null, reviewedVersion);
            try {
                PublicationResponse scheduled = support
                        .call(() -> serverClient.schedulePublication(auth, publicationId, request));
                return support.ok(support.toSummary(scheduled, ZoneId.of("UTC")));
            } catch (WebApplicationException failure) {
                if (approve && isForbidden(failure)) {
                    return ToolResponse.error(APPROVAL_FORBIDDEN);
                }
                throw failure;
            }
        });
    }

    private static boolean isForbidden(WebApplicationException failure) {
        Response response = failure.getResponse();
        return response != null && response.getStatus() == Response.Status.FORBIDDEN.getStatusCode();
    }

    private static String text(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (value == null || value instanceof String) {
            return (String) value;
        }
        throw new IllegalArgumentException(name + " must be a string");
    }

    private static boolean flag(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw new IllegalArgumentException(name + " must be a boolean");
    }
}
