package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitImportPathRequest(
        @NotBlank @Size(max = 4096) String path,
        LocalDate startDate,
        Boolean dryRun,
        Boolean aiGenerated) {

    public boolean effectiveDryRun() {
        return Boolean.TRUE.equals(dryRun);
    }
}
