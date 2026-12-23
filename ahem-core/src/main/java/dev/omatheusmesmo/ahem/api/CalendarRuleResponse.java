package dev.omatheusmesmo.ahem.api;

/**
 * A calendar rule, named as in {@link CalendarFindingResponse#rule()}.
 *
 * @param severity {@code ERROR}, {@code WARNING}, {@code INFO}, or {@code OFF} when the rule is disabled
 */
public record CalendarRuleResponse(String rule, String severity) {
}
