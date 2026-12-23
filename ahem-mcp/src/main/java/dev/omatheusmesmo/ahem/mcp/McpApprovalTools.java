package dev.omatheusmesmo.ahem.mcp;

import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;

@ApplicationScoped
public class McpApprovalTools {

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpApprovalTools(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Tool(name = McpApprovalToolFilter.APPROVE_TOOL_NAME, description = "Approve a single publication after explicit two-step human confirmation. First call get_publication, present the full preview (and the YouTube API ToS Sec 9.1 notice when applicable) to the human, and only invoke this tool with the returned confirmationHash after the human confirms. Disabled unless ahem.mcp.allow-approval=true. Requires approver role.", annotations = @Tool.Annotations(destructiveHint = true))
    public ToolResponse approvePublication(
            @ToolArg(description = "Publication UUID.") String id,
            @ToolArg(description = "Content-bound confirmationHash returned by get_publication after human review.") String confirmationHash,
            @ToolArg(description = "When true, bypass blocking calendar rule errors (default false).", required = false, defaultValue = "false") boolean force) {
        return support.execute(() -> {
            if (!support.allowApproval()) {
                return ToolResponse.error(
                        "MCP approval is disabled. Set ahem.mcp.allow-approval=true to enable two-step approval, or approve in the CLI or web UI.");
            }
            UUID publicationId = support.parseRequiredUuid(id, "id");
            String suppliedHash = support.requireNonBlank(confirmationHash, "confirmationHash");
            String auth = support.authorizationHeader();
            Optional<ToolResponse> stale = refuseStaleConfirmation(auth, publicationId, suppliedHash);
            if (stale.isPresent()) {
                return stale.get();
            }
            PublicationResponse approved = support.call(() -> serverClient.approvePublication(auth, publicationId, force));
            return support.ok(support.toDetail(approved, ZoneId.of("UTC")));
        });
    }

    Optional<ToolResponse> refuseStaleConfirmation(String auth, UUID publicationId, String suppliedHash) {
        PublicationResponse current = support.call(() -> serverClient.getPublication(auth, publicationId));
        if (ApprovalConfirmationHash.matches(ApprovalConfirmationHash.compute(current), suppliedHash)) {
            return Optional.empty();
        }
        return Optional.of(ToolResponse.error(
                "Confirmation hash is stale or does not match the current publication state. Call get_publication again, show the full preview (and YouTube ToS Sec 9.1 notice when applicable) to the human, and obtain explicit confirmation before retrying."));
    }
}
