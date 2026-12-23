package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitImportPathRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 4096, message = "must have at most {max} characters") String path,
        LocalDate startDate,
        Boolean dryRun,
        Boolean aiGenerated) {

    public boolean effectiveDryRun() {
        return Boolean.TRUE.equals(dryRun);
    }
}
