package dev.omatheusmesmo.ahem.application.web;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.PostService;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Series;

/** Creates a post from the web form, with a new series when none is chosen. */
@ApplicationScoped
public class NewPostUiService {

    private static final String FIRST_SERIES_NAME = "My posts";
    private static final int SERIES_OPTIONS = 100;
    private static final int TEXT_MAX_LENGTH = 255;
    private static final int ZONE_MAX_LENGTH = 64;
    private static final int LAST_YEAR = 9999;
    private static final int SLUG_ATTEMPTS = 20;

    private final SeriesService seriesService;
    private final PostService postService;
    private final SeriesRepository series;
    private final PostRepository posts;

    NewPostUiService(SeriesService seriesService, PostService postService, SeriesRepository series,
            PostRepository posts) {
        this.seriesService = seriesService;
        this.postService = postService;
        this.series = series;
        this.posts = posts;
    }

    /**
     * The empty form. A requested series or date that cannot be used is left out.
     */
    public NewPostPage blank(UUID ownerId, String requestedSeries, String requestedDate) {
        List<Series> options = options(ownerId);
        String selected = options.stream()
                .map(Series::slug)
                .filter(slug -> slug.equals(requestedSeries))
                .findFirst()
                .orElseGet(() -> options.isEmpty() ? "" : options.getFirst().slug());
        String date = requestedDate == null || date(requestedDate) == null ? "" : requestedDate;
        NewPostForm form = new NewPostForm("", date, selected, options.isEmpty() ? FIRST_SERIES_NAME : "",
                Series.DEFAULT_TIMEZONE, List.of());
        return page(options, form, List.of());
    }

    public NewPostPage rejected(UUID ownerId, NewPostForm form, List<ComposePage.Problem> problems) {
        return page(options(ownerId), form, problems);
    }

    /**
     * @throws InvalidDraftException when the form cannot become a post
     * @throws DomainException when the series cannot be created
     */
    @Transactional
    public Post create(UUID ownerId, NewPostForm form) {
        List<ComposePage.Problem> problems = problems(ownerId, form);
        if (!problems.isEmpty()) {
            throw new InvalidDraftException(problems);
        }
        String seriesSlug = form.series().isEmpty() ? createSeries(ownerId, form) : form.series();
        Series owning = seriesService.getBySlug(ownerId, seriesSlug);
        int ordinal = Math.addExact(posts.highestOrdinal(ownerId, owning.id()), 1);
        return postService.create(ownerId, seriesSlug, ordinal, Slugs.of(form.title(), "post"), form.title(),
                date(form.plannedDate()));
    }

    private String createSeries(UUID ownerId, NewPostForm form) {
        String base = Slugs.of(form.seriesName(), "series");
        String slug = base;
        for (int attempt = 2; attempt <= SLUG_ATTEMPTS && series.findBySlug(ownerId, slug).isPresent(); attempt++) {
            slug = base + "-" + attempt;
        }
        return seriesService.create(ownerId, slug, form.seriesName(), form.timezone(),
                Series.weekdays(form.quietWeekdays())).slug();
    }

    private List<ComposePage.Problem> problems(UUID ownerId, NewPostForm form) {
        List<ComposePage.Problem> problems = new ArrayList<>();
        required(problems, "post-title", "Title", form.title());
        if (!form.plannedDate().isEmpty() && date(form.plannedDate()) == null) {
            problems.add(new ComposePage.Problem("post-date", "Give the date as a date, for example 2027-03-01."));
        }
        if (form.series().isEmpty()) {
            required(problems, "series-name", "Series name", form.seriesName());
            if (form.timezone().length() > ZONE_MAX_LENGTH) {
                problems.add(new ComposePage.Problem("series-zone", "Give an IANA time zone, for example UTC."));
            }
        } else if (series.findBySlug(ownerId, form.series()).isEmpty()) {
            problems.add(new ComposePage.Problem("post-series", "Choose one of your series."));
        } else if (!form.seriesName().isEmpty()) {
            problems.add(new ComposePage.Problem("series-name",
                    "To create this series, choose New series above. Otherwise empty the name."));
        } else if (!form.quietWeekdays().isEmpty()) {
            problems.add(new ComposePage.Problem("series-name",
                    "Quiet days are set only on a new series. Choose New series above or untick them."));
        }
        return problems;
    }

    private static void required(List<ComposePage.Problem> problems, String anchor, String label, String value) {
        if (value.isEmpty()) {
            problems.add(new ComposePage.Problem(anchor, label + " is required."));
        } else if (value.length() > TEXT_MAX_LENGTH) {
            problems.add(new ComposePage.Problem(anchor, label + ": at most " + TEXT_MAX_LENGTH + " characters."));
        }
    }

    private static LocalDate date(String raw) {
        if (raw.isEmpty()) {
            return null;
        }
        try {
            LocalDate parsed = LocalDate.parse(raw);
            return parsed.getYear() < 1 || parsed.getYear() > LAST_YEAR ? null : parsed;
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private List<Series> options(UUID ownerId) {
        return seriesService.list(ownerId, PageRequest.first(SERIES_OPTIONS));
    }

    private static NewPostPage page(List<Series> options, NewPostForm form, List<ComposePage.Problem> problems) {
        return new NewPostPage(options, form, problems, invalid(problems, "post-title"),
                invalid(problems, "post-date"), invalid(problems, "post-series"), invalid(problems, "series-name"),
                invalid(problems, "series-zone"));
    }

    private static boolean invalid(List<ComposePage.Problem> problems, String anchor) {
        return problems.stream().anyMatch(problem -> problem.anchor().equals(anchor));
    }
}
