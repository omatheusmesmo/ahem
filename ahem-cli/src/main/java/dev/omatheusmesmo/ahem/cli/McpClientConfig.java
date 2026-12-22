package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Copy and paste configuration of MCP clients. The key is always the placeholder: the CLI never writes
 * a credential into these snippets.
 */
public final class McpClientConfig {

    public static final String DEFAULT_URL = "http://localhost:8081/mcp";
    public static final String KEY_PLACEHOLDER = "ahm_...";

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._~:/\\[\\]-]+");

    private McpClientConfig() {
    }

    public enum Client {
        CLAUDE_CODE("claude-code"),
        CLAUDE_DESKTOP("claude-desktop"),
        GENERIC("generic");

        private final String label;

        Client(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** The URL, when it can be pasted into a shell or a JSON string without quoting rules. */
    public static String requirePlainUrl(String url, String what) throws CliException {
        try {
            URI uri = new URI(url);
            boolean web = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
            if (web && uri.getHost() != null && uri.getRawUserInfo() == null && SAFE.matcher(url).matches()) {
                return url;
            }
        } catch (URISyntaxException ignored) {
            throw invalid(what);
        }
        throw invalid(what);
    }

    public static String snippet(Client client, String url) {
        return switch (client) {
            case CLAUDE_CODE -> "claude mcp add --transport http ahem " + url
                    + " --header \"Authorization: Bearer " + KEY_PLACEHOLDER + "\"";
            case CLAUDE_DESKTOP -> """
                    {
                      "mcpServers": {
                        "ahem": {
                          "command": "npx",
                          "args": ["-y", "mcp-remote", "%s", "--header", "Authorization:${AHEM_AUTH_HEADER}"],
                          "env": { "AHEM_AUTH_HEADER": "Bearer %s" }
                        }
                      }
                    }""".formatted(url, KEY_PLACEHOLDER);
            case GENERIC -> """
                    {
                      "mcpServers": {
                        "ahem": {
                          "type": "http",
                          "url": "%s",
                          "headers": { "Authorization": "Bearer %s" }
                        }
                      }
                    }""".formatted(url, KEY_PLACEHOLDER);
        };
    }

    private static CliException invalid(String what) {
        return CliException.usage(what + " must be a plain http or https URL without user information or query");
    }
}
