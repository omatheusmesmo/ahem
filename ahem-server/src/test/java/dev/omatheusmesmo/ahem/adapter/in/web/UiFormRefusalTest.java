package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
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
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The refusals that need seeded rows or the server log, so they run in the JVM only.
 */
@QuarkusTest
class UiFormRefusalTest {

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

    @Test
    void aRefusedEditKeepsTheTypedTextAndNamesTheField() {
        Publication publication = seed(PublicationStatus.SCHEDULED);
        String session = login();
        String typed = "typed-" + "x".repeat(300);

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("version", publication.version().toString())
                .formParam("text-0", typed)
                .when().post("/ui/publication/edit")
                .then().statusCode(422)
                .body(containsString(typed))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("exceeds"));
    }

    @Test
    void aStaleEditSaysSomebodyElseChangedItAndKeepsTheSubmittedVersion() {
        Publication publication = seed(PublicationStatus.SCHEDULED);
        String session = login();
        long stale = publication.version() + 7;

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("version", Long.toString(stale))
                .formParam("text-0", "my unsaved words")
                .when().post("/ui/publication/edit")
                .then().statusCode(409)
                .body(containsString("my unsaved words"))
                .body(containsString("Someone else changed this publication"))
                .body(containsString("Reload the saved version"))
                .body(containsString("name=\"version\" value=\"" + stale + "\""));
    }

    @Test
    void aSlotInThePastIsShownBesideTheTypedTime() {
        Publication publication = seed(PublicationStatus.SCHEDULED);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("localDateTime", "2001-02-03T04:05")
                .when().post("/ui/publication/schedule")
                .then().statusCode(422)
                .body(containsString("value=\"2001-02-03T04:05\""))
                .body(containsString("Scheduled time must be in the future"));
    }

    @Test
    void aRefusedMetricKeepsEveryTypedNumber() {
        Publication publication = seed(PublicationStatus.PUBLISHED);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("series", slugOf(publication))
                .formParam("likes", "41")
                .formParam("saves", "-3")
                .when().post("/ui/metrics/" + publication.id() + "/manual")
                .then().statusCode(400)
                .contentType(containsString("text/html"))
                .body(containsString("saves must be a non-negative integer."))
                .body(containsString("value=\"41\""))
                .body(containsString("value=\"-3\""));
    }

    @Test
    void aRefusedCalendarMoveKeepsTheTypedTimeBesideTheEvent() {
        Publication publication = seed(PublicationStatus.SCHEDULED);
        String session = login();
        String slug = slugOf(publication);

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("series", slug)
                .formParam("month", YearMonth.from(publication.scheduledAt().atZone(ZoneId.of(Series.DEFAULT_TIMEZONE)))
                        .toString())
                .formParam("localDateTime", "2001-02-03T04:05")
                .when().post("/ui/calendar/reschedule")
                .then().statusCode(422)
                .body(containsString("value=\"2001-02-03T04:05\""))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("Scheduled time must be in the future"));
    }

    @Test
    void aRefusedTaskMetricKeepsTheTypedNumbers() {
        Publication publication = seed(PublicationStatus.PUBLISHED);
        ManualTask task = manualTasks.openLinkedInMetrics(Owners.admin(), publication.id(),
                "https://linkedin.test/posts/form");
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("series", slugOf(publication))
                .formParam("likes", "41")
                .formParam("saves", "-3")
                .when().post("/ui/tasks/" + task.id() + "/metrics")
                .then().statusCode(400)
                .body(containsString("value=\"41\""))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("saves must be a non-negative integer."));
    }

    @Test
    void aRefusedInvitationKeepsTheNamesAndNeverThePassword() {
        TestUsers.Invitation invitation = TestUsers.invite("form-" + UUID.randomUUID() + "@example.org", "reader");
        String password = "made-up-passphrase-for-a-refused-form";

        String html = TestUsers.chooseAccount(invitation.token(), "ab", password).asString();

        assertTrue(html.contains("value=\"ab\""), html);
        assertTrue(html.contains("aria-invalid=\"true\""), html);
        assertTrue(html.contains("The user name must have"), html);
        assertFalse(html.contains(password), html);
    }

    private String slugOf(Publication publication) {
        UUID seriesId = posts.findById(Owners.admin(), publication.postId()).orElseThrow().seriesId();
        return seriesRepository.findById(Owners.admin(), seriesId).orElseThrow().slug();
    }

    private Publication seed(PublicationStatus status) {
        String slug = "ui-form-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), Network.X, "ext-" + slug, "@form", "Form",
                AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Form series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Form headline",
                LocalDate.now().plusDays(3)));
        UUID id = publications.save(new Publication(UUID.randomUUID(), Owners.admin(), post.id(), account, Network.X,
                PublicationFormat.X_THREAD, status, now.plus(3, ChronoUnit.DAYS), null,
                status == PublicationStatus.PUBLISHED ? now : null, null, null, null, false, null, null,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body", List.of(), null)), null, now,
                now)).id();
        return publications.findById(Owners.admin(), id).orElseThrow();
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }
}
