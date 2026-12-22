package dev.omatheusmesmo.ahem.mcp;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import io.quarkiverse.mcp.server.Resource;
import io.quarkiverse.mcp.server.ResourceResponse;
import io.quarkiverse.mcp.server.TextResourceContents;

@ApplicationScoped
public class McpCalendarResource {

    static final String CALENDAR_RULES_URI = "ahem://rules/calendar";

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpCalendarResource(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Resource(uri = CALENDAR_RULES_URI, name = "calendar-rules", title = "Calendar rules", description = "Calendar policy, daily publishing caps, and text and media limits per network and format, as the connected Ahem server enforces them.", mimeType = "application/json")
    public ResourceResponse calendarRules() {
        PublishingRulesResponse rules = support.read(() -> {
            String auth = support.authorizationHeader();
            return support.call(() -> serverClient.publishingRules(auth));
        });
        TextResourceContents contents = new TextResourceContents(
                CALENDAR_RULES_URI,
                support.toJson(rules),
                "application/json");
        return new ResourceResponse(contents);
    }
}
