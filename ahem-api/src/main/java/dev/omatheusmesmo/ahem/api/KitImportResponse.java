package dev.omatheusmesmo.ahem.api;

import java.util.List;

public record KitImportResponse(
        List<KitImportPublicationResult> created,
        List<KitImportPublicationResult> updated,
        List<KitImportSkippedResult> skipped,
        List<KitScanProblemResponse> scanProblems,
        List<CalendarFindingResponse> calendarFindings,
        List<KitCompositionFindingResponse> compositionFindings) {

    public KitImportResponse {
        created = created == null ? List.of() : List.copyOf(created);
        updated = updated == null ? List.of() : List.copyOf(updated);
        skipped = skipped == null ? List.of() : List.copyOf(skipped);
        scanProblems = scanProblems == null ? List.of() : List.copyOf(scanProblems);
        calendarFindings = calendarFindings == null ? List.of() : List.copyOf(calendarFindings);
        compositionFindings = compositionFindings == null ? List.of() : List.copyOf(compositionFindings);
    }
}
