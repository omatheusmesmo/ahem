package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/series/{slug}/shift}. Without {@code apply} nothing changes and the answer is the plan.
 * With {@code apply} the {@code confirmationHash} of that plan is required. {@code keepApproved} is open to the
 * {@code approver} role only.
 */
public record SeriesShiftRequest(
        @NotNull(message = "is required") LocalDate from,
        @NotNull(message = "is required") @Min(value = -SeriesShiftRequest.MAX_DAYS, message = "must be at least {value}") @Max(value = SeriesShiftRequest.MAX_DAYS, message = "must be at most {value}") Integer byDays,
        Boolean apply,
        Boolean keepApproved,
        @Size(max = 64, message = "must have at most {max} characters") String confirmationHash) {

    public static final int MAX_DAYS = 3650;

    @AssertTrue(message = "byDays must not be zero")
    public boolean isMoving() {
        return byDays == null || byDays != 0;
    }
}
