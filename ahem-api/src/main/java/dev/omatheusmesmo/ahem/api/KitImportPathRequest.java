package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;

public record KitImportPathRequest(
        @NotBlank String path,
        LocalDate startDate,
        Boolean dryRun,
        Boolean aiGenerated) {

    public boolean effectiveDryRun() {
        return Boolean.TRUE.equals(dryRun);
    }
}
