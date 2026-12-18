package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;

public record ApplyDefaultSlotsRequest(@NotNull LocalDate startDate) {
}
