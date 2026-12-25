package dev.omatheusmesmo.ahem.api;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record KitPublicationRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String kitFolder,
        @NotBlank(message = "is required: one of X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_VIDEO, LINKEDIN_POST, INSTAGRAM_CAROUSEL, INSTAGRAM_REEL, INSTAGRAM_IMAGE, YOUTUBE_SHORT, YOUTUBE_VIDEO") @Size(max = 32, message = "must have at most {max} characters") @Pattern(regexp = "X_THREAD|LINKEDIN_DOCUMENT|LINKEDIN_VIDEO|LINKEDIN_POST|INSTAGRAM_CAROUSEL|INSTAGRAM_REEL|INSTAGRAM_IMAGE|YOUTUBE_SHORT|YOUTUBE_VIDEO", message = "must be one of X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_VIDEO, LINKEDIN_POST, INSTAGRAM_CAROUSEL, INSTAGRAM_REEL, INSTAGRAM_IMAGE, YOUTUBE_SHORT, YOUTUBE_VIDEO") String format,
        LocalTime scheduledTime,
        Boolean aiGenerated,
        Boolean madeForKids,
        @NotEmpty(message = "must not be empty; give at least one entry") @Size(max = 50, message = "must have at most {max} entries") List<@Valid KitItemRequest> items) {
}
