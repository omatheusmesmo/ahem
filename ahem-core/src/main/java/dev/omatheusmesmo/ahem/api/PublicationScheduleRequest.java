package dev.omatheusmesmo.ahem.api;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/publications/{id}/schedule}. Accepts either an offset timestamp or
 * a local date-time together with an optional IANA time zone (defaulting to the series time zone or
 * UTC when standalone). {@code approve} is an explicit request, open to the {@code approver} role only, to approve
 * the publication in the same operation; left out, scheduling never approves. {@code force} overrides calendar
 * errors for that approval.
 */
public record PublicationScheduleRequest(
        OffsetDateTime scheduledAt,
        LocalDateTime localDateTime,
        @Size(max = 64, message = "must have at most {max} characters") String zone,
        Boolean approve,
        Boolean force) {

    @AssertTrue(message = "force is only accepted together with approve")
    public boolean isForceWithApproval() {
        return !Boolean.TRUE.equals(force) || Boolean.TRUE.equals(approve);
    }
}
