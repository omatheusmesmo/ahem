package dev.omatheusmesmo.ahem.mcp;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarRulesResult;
import io.quarkiverse.mcp.server.Resource;
import io.quarkiverse.mcp.server.ResourceResponse;
import io.quarkiverse.mcp.server.TextResourceContents;

@ApplicationScoped
public class McpCalendarResource {

    static final String CALENDAR_RULES_URI = "ahem://rules/calendar";

    private final McpSupport support;

    McpCalendarResource(McpSupport support) {
        this.support = support;
    }

    @Resource(uri = CALENDAR_RULES_URI, name = "calendar-rules", title = "Calendar rules", description = "Default calendar policy: minimum lead time, default local time slots per network, rule severities, and conservative daily publishing caps.", mimeType = "application/json")
    public ResourceResponse calendarRules() {
        Map<String, String> defaultSlots = new LinkedHashMap<>();
        defaultSlots.put("x", "09:00");
        defaultSlots.put("linkedin", "10:00");
        defaultSlots.put("instagram", "12:00");
        defaultSlots.put("youtube", "17:00");

        Map<String, String> rules = new LinkedHashMap<>();
        rules.put("PAST_SCHEDULE", "ERROR");
        rules.put("MIN_LEAD_TIME", "ERROR");
        rules.put("DUPLICATE_SLOT", "ERROR");
        rules.put("DAILY_CAP_EXCEEDED", "ERROR");
        rules.put("CONSECUTIVE_NETWORK_POST", "WARNING");

        Map<String, Integer> caps = new LinkedHashMap<>();
        caps.put("x", 30);
        caps.put("linkedin", 5);
        caps.put("instagram", 10);
        caps.put("youtube", 5);

        CalendarRulesResult payload = new CalendarRulesResult(
                "PT15M",
                defaultSlots,
                rules,
                caps,
                "Default policy values; call validate_calendar for authoritative server-side enforcement.");
        TextResourceContents contents = new TextResourceContents(
                CALENDAR_RULES_URI,
                support.toJson(payload),
                "application/json");
        return new ResourceResponse(contents);
    }
}
