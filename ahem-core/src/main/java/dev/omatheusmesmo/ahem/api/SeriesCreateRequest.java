package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/series}.
 */
public record SeriesCreateRequest(
        @NotBlank(message = "is required and must not be blank") @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,127}", message = "must be 1 to 128 lowercase letters, digits or hyphens, starting with a letter or digit") String slug,
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String title,
        @Size(max = 64, message = "must have at most {max} characters") String timezone,
        @Size(max = 7, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Pattern(regexp = WEEKDAY, message = WEEKDAY_MESSAGE) String> quietWeekdays) {

    static final String WEEKDAY = "MONDAY|TUESDAY|WEDNESDAY|THURSDAY|FRIDAY|SATURDAY|SUNDAY";

    static final String WEEKDAY_MESSAGE = "must be one of MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY";

    public SeriesCreateRequest {
        quietWeekdays = quietWeekdays == null ? List.of() : quietWeekdays;
    }
}
