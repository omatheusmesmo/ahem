package dev.omatheusmesmo.ahem.api;

import java.util.List;

public record CalendarResponse(List<CalendarDayResponse> days, List<CalendarFindingResponse> findings) {
}
