package dev.omatheusmesmo.ahem.application.web;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * @param series the slug of an existing series, or empty to create one from {@code seriesName} and
 *        {@code timezone}
 */
@RegisterForReflection
public record NewPostForm(String title, String plannedDate, String series, String seriesName, String timezone) {

    public NewPostForm {
        title = stripped(title);
        plannedDate = stripped(plannedDate);
        series = stripped(series);
        seriesName = stripped(seriesName);
        timezone = stripped(timezone);
    }

    private static String stripped(String value) {
        return value == null ? "" : value.strip();
    }
}
