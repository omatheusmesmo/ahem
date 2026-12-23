package dev.omatheusmesmo.ahem.mcp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.api.ProblemResponse;
import dev.omatheusmesmo.ahem.api.ProblemViolation;
import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationStepResponse;
import dev.omatheusmesmo.ahem.client.ProxyRefusal;
import dev.omatheusmesmo.ahem.client.ProxyTokenException;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationDetailResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationItemDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationMediaDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationStepDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationSummary;
import io.quarkiverse.mcp.server.JsonRpcErrorCodes;
import io.quarkiverse.mcp.server.McpException;
import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
public class McpSupport {

    static final int PREVIEW_LIMIT = 140;
    private static final Set<String> MCP_ALLOWED_ACTIONS = Set.of("edit", "schedule", "cancel");
    private static final String TRUNCATED_SUFFIX = "... [truncated; call get_publication for full text]";

    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final McpConfig mcpConfig;
    private final CurrentVertxRequest currentVertxRequest;

    private final McpProxy proxy;

    McpSupport(
            JsonMapper jsonMapper,
            Validator validator,
            McpConfig mcpConfig,
            CurrentVertxRequest currentVertxRequest,
            McpProxy proxy) {
        this.proxy = proxy;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.mcpConfig = mcpConfig;
        this.currentVertxRequest = currentVertxRequest;
    }

    String authorizationHeader() {
        RoutingContext context = currentVertxRequest.getCurrent();
        if (context == null || context.request() == null) {
            throw new IllegalArgumentException("Missing HTTP request context for authorization");
        }
        String header = context.request().getHeader("Authorization");
        if (header == null || header.isBlank()) {
            throw new IllegalArgumentException("Missing Authorization header");
        }
        return header;
    }

    boolean allowApproval() {
        return mcpConfig.allowApproval();
    }

    ToolResponse execute(Supplier<ToolResponse> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException invalid) {
            return ToolResponse.error(invalid.getMessage());
        } catch (WebApplicationException failure) {
            return ToolResponse.error(proxy.credentials().redact(formatProblem(failure)));
        } catch (ProxyTokenException failure) {
            return ToolResponse.error(failure.getMessage());
        } catch (ProcessingException failure) {
            return ToolResponse.error(describe(failure));
        }
    }

    /**
     * The resource counterpart of {@link #execute}: a resource has no error result, so a failure
     * becomes a JSON-RPC error carrying the same message.
     */
    <T> T read(Supplier<T> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException invalid) {
            throw new McpException(invalid.getMessage(), JsonRpcErrorCodes.INVALID_REQUEST);
        } catch (WebApplicationException failure) {
            throw new McpException(proxy.credentials().redact(formatProblem(failure)),
                    JsonRpcErrorCodes.INTERNAL_ERROR);
        } catch (ProxyTokenException failure) {
            throw new McpException(failure.getMessage(), JsonRpcErrorCodes.INTERNAL_ERROR);
        } catch (ProcessingException failure) {
            throw new McpException(describe(failure), JsonRpcErrorCodes.INTERNAL_ERROR);
        }
    }

    /**
     * One call to the server. When a proxy refuses the token from the token command, the command runs
     * again and the call is repeated once: a refused request never reached the server.
     */
    <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ProcessingException failure) {
            McpProxyRefusedException refused = find(failure, McpProxyRefusedException.class);
            if (refused == null || !refused.refusal().retryable()
                    || !proxy.credentials().expire(refused.sent())) {
                throw failure;
            }
            return request.get();
        }
    }

    private static String describe(ProcessingException failure) {
        McpProxyRefusedException refused = find(failure, McpProxyRefusedException.class);
        if (refused != null) {
            return ProxyRefusal.TITLE + ": " + refused.refusal().message();
        }
        ProxyTokenException token = find(failure, ProxyTokenException.class);
        return token == null ? "Ahem server is unreachable" : token.getMessage();
    }

    private static <T extends Throwable> T find(Throwable failure, Class<T> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }

    /** The payload as structured content, repeated as text for clients that read only that. */
    ToolResponse structured(boolean error, Object payload) {
        return new ToolResponse(error, List.of(new TextContent(toJson(payload))), payload, null);
    }

    /** The body of a problem that carries findings, or {@code null} when it is something else. */
    <T> T refusal(WebApplicationException failure, Class<T> type) {
        Response response = failure.getResponse();
        if (response == null || response.getStatus() != 422 || !response.bufferEntity()) {
            return null;
        }
        try {
            return response.readEntity(type);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    ToolResponse ok(Object payload) {
        return ToolResponse.success(toJson(payload));
    }

    String toJson(Object payload) {
        return jsonMapper.writeValueAsString(payload);
    }

    String approvalNote() {
        if (mcpConfig.allowApproval()) {
            return "Two-step MCP approval is enabled. Call get_publication, present the full preview (and YouTube ToS Sec 9.1 notice when applicable) to the human, and only call approve_publication with its confirmationHash after explicit human confirmation.";
        }
        return "Publishing requires explicit human approval in the CLI or web UI (ahem.mcp.allow-approval=false).";
    }

    void requireValidPage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be greater than or equal to 0");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }
    }

    <T> void validate(T value) {
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            String message = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new IllegalArgumentException("Validation failed: " + message);
        }
    }

    UUID parseRequiredUuid(String raw, String field) {
        String text = requireNonBlank(raw, field);
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(field + " must be a valid UUID");
        }
    }

    UUID parseOptionalUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseRequiredUuid(raw, field);
    }

    LocalDate parseRequiredDate(String raw, String field) {
        String text = requireNonBlank(raw, field);
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException(field + " must be an ISO-8601 date (YYYY-MM-DD)");
        }
    }

    LocalDate parseOptionalDate(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseRequiredDate(raw, field);
    }

    OffsetDateTime parseOptionalOffsetDateTime(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim());
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException(field + " must be an ISO-8601 timestamp with offset");
        }
    }

    LocalDateTime parseOptionalLocalDateTime(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(raw.trim());
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException(field + " must be an ISO-8601 local date-time (YYYY-MM-DDTHH:MM)");
        }
    }

    String requireNonBlank(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return raw.trim();
    }

    String blankToNull(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    String formatLocal(Instant instant, ZoneId zone) {
        if (instant == null) {
            return null;
        }
        ZoneId effective = zone == null ? ZoneId.of("UTC") : zone;
        return instant.atZone(effective).toLocalDateTime().toString();
    }

    TruncatedText truncate(String text) {
        if (text == null) {
            return new TruncatedText("", false);
        }
        if (text.length() <= PREVIEW_LIMIT) {
            return new TruncatedText(text, false);
        }
        return new TruncatedText(text.substring(0, PREVIEW_LIMIT) + TRUNCATED_SUFFIX, true);
    }

    List<String> allowedNextActions(List<String> serverActions) {
        if (serverActions == null) {
            return List.of();
        }
        return serverActions.stream()
                .filter(action -> MCP_ALLOWED_ACTIONS.contains(action)
                        || ("approve".equals(action) && mcpConfig.allowApproval()))
                .toList();
    }

    PublicationSummary toSummary(PublicationResponse pub, ZoneId zone) {
        String firstText = pub.items() == null || pub.items().isEmpty() ? ""
                : pub.items().stream()
                        .min(Comparator.comparingInt(PublicationItemResponse::position))
                        .map(item -> item.text() == null ? "" : item.text())
                        .orElse("");
        TruncatedText preview = truncate(firstText);
        ZoneId effective = zone == null ? ZoneId.of("UTC") : zone;
        return new PublicationSummary(
                pub.id(),
                pub.postId(),
                pub.accountId(),
                pub.network(),
                pub.format(),
                pub.status(),
                pub.scheduledAt(),
                formatLocal(pub.scheduledAt(), effective),
                effective.getId(),
                pub.aiGenerated(),
                pub.madeForKids(),
                pub.estimatedCostUsd(),
                pub.version(),
                preview.text(),
                preview.truncated(),
                pub.externalId(),
                pub.permalink(),
                pub.failureReason(),
                allowedNextActions(pub.allowedActions()),
                approvalNote());
    }

    PublicationDetailResult toDetail(PublicationResponse pub, ZoneId zone) {
        ZoneId effective = zone == null ? ZoneId.of("UTC") : zone;
        List<PublicationItemDetail> items = (pub.items() == null ? List.<PublicationItemResponse> of() : pub.items())
                .stream()
                .sorted(Comparator.comparingInt(PublicationItemResponse::position))
                .map(item -> new PublicationItemDetail(
                        item.id(),
                        item.position(),
                        item.title(),
                        item.text(),
                        (item.media() == null ? List.<PublicationMediaResponse> of() : item.media()).stream()
                                .sorted(Comparator.comparingInt(PublicationMediaResponse::position))
                                .map(m -> new PublicationMediaDetail(m.mediaAssetId(), m.position(), m.role(), m.altText()))
                                .toList(),
                        item.altText()))
                .toList();
        List<PublicationStepDetail> steps = (pub.steps() == null ? List.<PublicationStepResponse> of() : pub.steps())
                .stream()
                .sorted(Comparator.comparingInt(PublicationStepResponse::position))
                .map(s -> new PublicationStepDetail(
                        s.id(),
                        s.position(),
                        s.action(),
                        s.status(),
                        s.externalRef(),
                        s.attempts(),
                        s.waitCount(),
                        s.nextAttemptAt(),
                        s.lastError(),
                        s.updatedAt()))
                .toList();
        boolean isYouTube = "YOUTUBE".equalsIgnoreCase(pub.network());
        return new PublicationDetailResult(
                pub.id(),
                pub.postId(),
                pub.accountId(),
                pub.network(),
                pub.format(),
                pub.status(),
                pub.scheduledAt(),
                formatLocal(pub.scheduledAt(), effective),
                effective.getId(),
                pub.approvedAt(),
                pub.publishedAt(),
                pub.externalId(),
                pub.permalink(),
                pub.failureReason(),
                pub.aiGenerated(),
                pub.madeForKids(),
                pub.estimatedCostUsd(),
                pub.version(),
                items,
                steps,
                allowedNextActions(pub.allowedActions()),
                ApprovalConfirmationHash.compute(pub),
                isYouTube ? ApprovalConfirmationHash.YOUTUBE_UPLOAD_NOTICE : null,
                isYouTube && pub.madeForKids() == null ? ApprovalConfirmationHash.YOUTUBE_MADE_FOR_KIDS_NOTE : null,
                approvalNote());
    }

    private static String formatProblem(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null) {
            return "Server request failed";
        }
        int status = response.getStatus();
        try {
            ProblemResponse problem = response.readEntity(ProblemResponse.class);
            if (problem != null) {
                StringBuilder out = new StringBuilder();
                out.append("HTTP ").append(status).append(": ")
                        .append(problem.title() == null ? "Request failed" : problem.title());
                if (problem.detail() != null && !problem.detail().isBlank()) {
                    out.append(" - ").append(problem.detail());
                }
                if (problem.violations() != null && !problem.violations().isEmpty()) {
                    String violations = problem.violations().stream()
                            .map(ProblemViolation::message)
                            .collect(Collectors.joining("; "));
                    out.append(" (").append(violations).append(")");
                }
                if (problem.instance() != null && !problem.instance().isBlank()) {
                    out.append(" [").append(problem.instance()).append(']');
                }
                return out.toString();
            }
        } catch (RuntimeException ignored) {
        }
        return "HTTP " + status + ": " + response.getStatusInfo().getReasonPhrase();
    }

    record TruncatedText(String text, boolean truncated) {
    }
}
