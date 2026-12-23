package dev.omatheusmesmo.ahem.api;

import java.util.List;

public record AgendaResponse(
        String seriesSlug,
        String seriesTitle,
        String timezone,
        String language,
        List<AgendaDayResponse> days) {
}
