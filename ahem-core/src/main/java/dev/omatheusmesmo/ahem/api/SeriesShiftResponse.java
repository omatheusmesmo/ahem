package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

/**
 * The plan of a series shift, or what it did when {@code applied} is true. {@code blocked} says that a finding of
 * severity {@code ERROR} stops it. {@code needsApproval} lists the approved publications that are left
 * {@code SCHEDULED}.
 */
public record SeriesShiftResponse(
        boolean applied,
        boolean blocked,
        String timezone,
        String confirmationHash,
        List<ShiftedPublicationResponse> publications,
        List<SkippedPublicationResponse> skipped,
        List<UUID> needsApproval,
        List<CalendarFindingResponse> findings) {
}
