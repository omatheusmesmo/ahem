package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record KitImportRequest(
        @NotNull(message = "is required") @Valid KitDescriptorRequest descriptor,
        LocalDate startDate,
        Boolean dryRun,
        Boolean aiGenerated) {

    public boolean effectiveDryRun() {
        return Boolean.TRUE.equals(dryRun);
    }
}
