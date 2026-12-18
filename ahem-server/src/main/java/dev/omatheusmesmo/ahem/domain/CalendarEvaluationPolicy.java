package dev.omatheusmesmo.ahem.domain;

import java.time.Duration;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public record CalendarEvaluationPolicy(
        Duration minLeadTime,
        Map<Network, LocalTime> defaultSlots,
        Map<CalendarRule, FindingSeverity> ruleSeverity) {

    public CalendarEvaluationPolicy {
        Objects.requireNonNull(minLeadTime, "minLeadTime");
        defaultSlots = Map.copyOf(defaultSlots);
        ruleSeverity = Map.copyOf(ruleSeverity);
    }

    public FindingSeverity severityFor(CalendarRule rule) {
        return ruleSeverity.get(rule);
    }

    public static Map<Network, LocalTime> builtinDefaultSlots() {
        Map<Network, LocalTime> slots = new EnumMap<>(Network.class);
        slots.put(Network.LINKEDIN, LocalTime.of(9, 0));
        slots.put(Network.X, LocalTime.of(10, 0));
        slots.put(Network.INSTAGRAM, LocalTime.of(12, 0));
        slots.put(Network.YOUTUBE, LocalTime.of(17, 0));
        return Map.copyOf(slots);
    }
}
