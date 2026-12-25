package dev.omatheusmesmo.ahem.application.web;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What the new post form renders: the series to choose from and the values as they were typed.
 */
@RegisterForReflection
public record NewPostPage(List<Series> seriesOptions, NewPostForm form, List<ComposePage.Problem> problems,
        boolean titleInvalid, boolean dateInvalid, boolean seriesInvalid, boolean nameInvalid, boolean zoneInvalid) {

    public List<Weekday> weekdays() {
        return Arrays.stream(DayOfWeek.values())
                .map(day -> new Weekday(day.name(), day.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                        form.quietWeekdays().contains(day.name())))
                .toList();
    }

    @RegisterForReflection
    public record Weekday(String value, String label, boolean ticked) {
    }
}
