package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * The effective calendar policy.
 *
 * @param minLeadTime ISO-8601 duration
 * @param maxPublicationsPerNetworkPerDay the number the {@code MAX_PER_NETWORK_PER_DAY} rule allows
 */
public record CalendarRulesResponse(
        String minLeadTime,
        int maxPublicationsPerNetworkPerDay,
        List<CalendarSlotResponse> defaultSlots,
        List<CalendarRuleResponse> rules) {
}
