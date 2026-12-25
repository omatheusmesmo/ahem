package dev.omatheusmesmo.ahem.application.web;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * @param series the slug of an existing series, or empty to create one from {@code seriesName} and
 *        {@code timezone}
 * @param quietWeekdays the ticked days of a new series
 */
@RegisterForReflection
public record NewPostForm(String title, String plannedDate, String series, String seriesName, String timezone,
        List<String> quietWeekdays) {

    public NewPostForm {
        title = stripped(title);
        plannedDate = stripped(plannedDate);
        series = stripped(series);
        seriesName = stripped(seriesName);
        timezone = stripped(timezone);
        quietWeekdays = quietWeekdays == null ? List.of() : List.copyOf(quietWeekdays);
    }

    private static String stripped(String value) {
        return value == null ? "" : value.strip();
    }
}
