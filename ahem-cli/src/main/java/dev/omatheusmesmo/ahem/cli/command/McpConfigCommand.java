package dev.omatheusmesmo.ahem.cli.command;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.McpClientConfig;
import dev.omatheusmesmo.ahem.cli.McpClientConfig.Client;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "config", description = "Print MCP client configuration, with a placeholder instead of the key")
public class McpConfigCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "client", description = "claude-code (the default), claude-desktop or generic")
    String client;

    @Option(name = "url", description = "URL of the ahem-mcp endpoint, by default http://localhost:8081/mcp")
    String url;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Client chosen = client();
        String endpoint = McpClientConfig.requirePlainUrl(url == null ? McpClientConfig.DEFAULT_URL : url, "--url");
        String server = McpClientConfig.requirePlainUrl(session.settings().server(), "The server URL");
        String snippet = McpClientConfig.snippet(chosen, endpoint);
        String note = "Start ahem-mcp with AHEM_MCP_SERVER_URL=" + server + ". Replace "
                + McpClientConfig.KEY_PLACEHOLDER
                + " with a key made for this agent, with the editor role and an expiry:"
                + " ahem keys create --name agent --roles editor --expires-at <instant>";
        if ("json".equals(options.rawOutput())) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("client", chosen.label());
            fields.put("url", endpoint);
            fields.put("serverUrl", server);
            fields.put("snippet", snippet);
            fields.put("note", note);
            session.output().print(fields);
            return;
        }
        System.out.println(snippet);
        System.err.println(note);
    }

    private Client client() throws CliException {
        String wanted = client == null ? Client.CLAUDE_CODE.label() : client;
        return Arrays.stream(Client.values()).filter(value -> value.label().equals(wanted)).findFirst()
                .orElseThrow(() -> CliException.usage("--client must be claude-code, claude-desktop or generic"));
    }
}
