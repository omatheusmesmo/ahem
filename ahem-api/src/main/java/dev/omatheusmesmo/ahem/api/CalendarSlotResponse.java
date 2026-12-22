package dev.omatheusmesmo.ahem.api;

/**
 * Default time of day of a network, local to the series time zone.
 */
public record CalendarSlotResponse(String network, String localTime) {
}
