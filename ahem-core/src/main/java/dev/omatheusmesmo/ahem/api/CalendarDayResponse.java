package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CalendarDayResponse(LocalDate date, List<UUID> publicationIds) {
}
