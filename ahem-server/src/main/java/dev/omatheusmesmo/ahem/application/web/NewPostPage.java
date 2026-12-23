package dev.omatheusmesmo.ahem.application.web;

import java.util.List;

import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What the new post form renders: the series to choose from and the values as they were typed.
 */
@RegisterForReflection
public record NewPostPage(List<Series> seriesOptions, NewPostForm form, List<ComposePage.Problem> problems,
        boolean titleInvalid, boolean dateInvalid, boolean seriesInvalid, boolean nameInvalid, boolean zoneInvalid) {
}
