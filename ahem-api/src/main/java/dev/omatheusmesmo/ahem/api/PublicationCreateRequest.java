package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/publications}.
 */
public record PublicationCreateRequest(
        UUID postId,
        @NotNull(message = "is required") UUID accountId,
        @NotBlank(message = "is required: one of X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_VIDEO, LINKEDIN_POST, INSTAGRAM_CAROUSEL, INSTAGRAM_REEL, INSTAGRAM_IMAGE, YOUTUBE_SHORT, YOUTUBE_VIDEO") @Size(max = 32, message = "must have at most {max} characters") String format,
        OffsetDateTime scheduledAt,
        Boolean aiGenerated,
        Boolean madeForKids,
        @NotEmpty(message = "must not be empty; give at least one entry") @Size(max = PublicationCreateRequest.MAX_ITEMS, message = "must have at most {max} entries") List<@Valid PublicationItemRequest> items) {

    public static final int MAX_ITEMS = 50;

    public PublicationCreateRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public PublicationCreateRequest(
            UUID postId,
            UUID accountId,
            String format,
            OffsetDateTime scheduledAt,
            Boolean aiGenerated,
            List<PublicationItemRequest> items) {
        this(postId, accountId, format, scheduledAt, aiGenerated, null, items);
    }

    public boolean effectiveAiGenerated() {
        return Boolean.TRUE.equals(aiGenerated);
    }
}
