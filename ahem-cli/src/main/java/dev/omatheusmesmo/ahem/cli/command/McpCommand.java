package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "mcp", description = "Help to connect agents to the Ahem MCP server", groupCommands = {
        McpConfigCommand.class })
public class McpCommand extends GroupCommand {
}
