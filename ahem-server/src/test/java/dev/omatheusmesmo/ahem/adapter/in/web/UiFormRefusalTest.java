package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemLog;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The form refusals on the JVM, with the one that needs the server log.
 */
@QuarkusTest
class UiFormRefusalTest extends UiFormRefusalAssertions {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern ERROR_ID = Pattern.compile("errorId: <code>([0-9a-f-]{36})</code>");

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Inject
    ManualTasks manualTasks;

    @Test
    void anUnexpectedFailureShowsNothingOfItAndAnErrorIdThatIsInTheLog() {
        List<String> logged = new CopyOnWriteArrayList<>();
        Handler collector = new Handler() {
            @Override
            public void publish(LogRecord entry) {
                logged.add(entry.getMessage());
            }

            @Override
            public void flush() {
                logged.size();
            }

            @Override
            public void close() {
                logged.clear();
            }
        };
        Logger log = Logger.getLogger(ProblemLog.CATEGORY);
        log.addHandler(collector);
        try {
            String html = given().cookie(SESSION_COOKIE, login())
                    .when().get("/ui/probe/unexpected")
                    .then().statusCode(500)
                    .contentType(containsString("text/html"))
                    .body(containsString("Something went wrong"))
                    .body(not(containsString(UiProbeResource.INTERNAL_DETAIL)))
                    .body(not(containsString("IllegalStateException")))
                    .extract().asString();
            Matcher errorId = ERROR_ID.matcher(html);
            assertTrue(errorId.find(), html);
            assertTrue(logged.stream().anyMatch(line -> line.contains(errorId.group(1))), logged::toString);
        } finally {
            log.removeHandler(collector);
        }
    }

    @Override
    protected Seeded seed(PublicationStatus status) {
        String slug = "ui-form-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID account = accounts
                .save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@form", "Form",
                        AccountStatus.ACTIVE, now, now))
                .id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Form series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Form headline",
                LocalDate.now().plusDays(3)));
        UUID id = publications.save(new Publication(UUID.randomUUID(), Owners.admin(), post.id(), account, Network.X,
                PublicationFormat.X_THREAD, status, now.plus(3, ChronoUnit.DAYS), null,
                status == PublicationStatus.PUBLISHED ? now : null, null, null, null, false, null, null,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body", List.of(), null)), null, now,
                now)).id();
        Publication saved = publications.findById(Owners.admin(), id).orElseThrow();
        return new Seeded(id, saved.version(), saved.scheduledAt(), slug);
    }

    @Override
    protected UUID openTask(UUID publicationId) {
        return manualTasks.openLinkedInMetrics(Owners.admin(), publicationId, "https://linkedin.test/posts/form").id();
    }
}
