package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * The rules and limits a server enforces, with its configuration applied.
 */
public record PublishingRulesResponse(CalendarRulesResponse calendar, List<NetworkRulesResponse> networks) {
}
