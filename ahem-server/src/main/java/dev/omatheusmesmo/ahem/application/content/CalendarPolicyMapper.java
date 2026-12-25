package dev.omatheusmesmo.ahem.application.content;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.domain.CalendarEvaluationPolicy;
import dev.omatheusmesmo.ahem.domain.CalendarRule;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Network;

@ApplicationScoped
public class CalendarPolicyMapper {

    private final CalendarPolicy config;

    CalendarPolicyMapper(CalendarPolicy config) {
        this.config = config;
    }

    public CalendarEvaluationPolicy evaluationPolicy() {
        Duration lead = config.minLeadTime();
        Map<Network, LocalTime> slots = mapSlots(config.slots());
        Map<CalendarRule, FindingSeverity> severities = new EnumMap<>(CalendarRule.class);
        putIfEnabled(severities, CalendarRule.MAX_PER_NETWORK_PER_DAY, config.rules().maxPerNetworkPerDay());
        putIfEnabled(severities, CalendarRule.MIN_LEAD_TIME, config.rules().minLeadTime());
        putIfEnabled(severities, CalendarRule.FORMAT_MIX, config.rules().formatMix());
        putIfEnabled(severities, CalendarRule.FORMAT_REPEAT, config.rules().formatRepeat());
        putIfEnabled(severities, CalendarRule.YOUTUBE_LONG_AND_SHORT_SAME_DAY,
                config.rules().youtubeLongAndShortSameDay());
        putIfEnabled(severities, CalendarRule.SERIES_GAP, config.rules().seriesGap());
        putIfEnabled(severities, CalendarRule.QUIET_WEEKDAY, config.rules().quietWeekday());
        return new CalendarEvaluationPolicy(lead, slots, Map.copyOf(severities));
    }

    private static void putIfEnabled(Map<CalendarRule, FindingSeverity> severities, CalendarRule rule,
            String configured) {
        FindingSeverity severity = FindingSeverity.fromPolicy(configured);
        if (severity != null) {
            severities.put(rule, severity);
        }
    }

    private static Map<Network, LocalTime> mapSlots(Map<String, String> raw) {
        Map<Network, LocalTime> defaults = CalendarEvaluationPolicy.builtinDefaultSlots();
        if (raw == null || raw.isEmpty()) {
            return defaults;
        }
        Map<Network, LocalTime> mapped = new EnumMap<>(Network.class);
        mapped.putAll(defaults);
        for (var entry : raw.entrySet()) {
            Network network = switch (entry.getKey().toLowerCase(Locale.ROOT)) {
                case "linkedin" -> Network.LINKEDIN;
                case "x" -> Network.X;
                case "instagram" -> Network.INSTAGRAM;
                case "youtube", "youtube-short" -> Network.YOUTUBE;
                default -> throw new DomainException("Unknown calendar slot key: " + entry.getKey());
            };
            try {
                mapped.put(network, LocalTime.parse(entry.getValue()));
            } catch (DateTimeParseException invalid) {
                throw new DomainException("Invalid calendar slot time for " + entry.getKey() + ": " + entry.getValue());
            }
        }
        return Map.copyOf(mapped);
    }
}
