package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/publications/approve}. Either {@code ids} or {@code series} (with
 * optional {@code from}/{@code to}) must be given. {@code reviewed} lists what the person was shown: every
 * publication that would be approved has to be in it at its current version, otherwise nothing is approved.
 */
public record BulkApproveRequest(
        @Size(max = 500, message = "must have at most {max} entries") List<UUID> ids,
        @Size(max = 255, message = "must have at most {max} characters") String series,
        OffsetDateTime from,
        OffsetDateTime to,
        Boolean force,
        @NotNull(message = "is required") @Size(max = 500, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Valid ReviewedPublication> reviewed) {
}
