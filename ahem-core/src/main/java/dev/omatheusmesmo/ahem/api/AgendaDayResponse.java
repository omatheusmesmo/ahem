package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;

public record AgendaDayResponse(
        LocalDate date,
        List<AgendaPublicationResponse> publications) {
}
