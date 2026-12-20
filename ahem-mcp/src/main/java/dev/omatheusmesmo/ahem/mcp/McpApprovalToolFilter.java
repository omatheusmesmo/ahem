package dev.omatheusmesmo.ahem.mcp;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.mcp.server.FilterContext;
import io.quarkiverse.mcp.server.ToolFilter;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;

@ApplicationScoped
public class McpApprovalToolFilter implements ToolFilter {

    static final String APPROVE_TOOL_NAME = "approve_publication";

    private final McpConfig mcpConfig;

    McpApprovalToolFilter(McpConfig mcpConfig) {
        this.mcpConfig = mcpConfig;
    }

    @Override
    public boolean test(ToolInfo tool, FilterContext context) {
        if (APPROVE_TOOL_NAME.equals(tool.name())) {
            return mcpConfig.allowApproval();
        }
        return true;
    }
}
