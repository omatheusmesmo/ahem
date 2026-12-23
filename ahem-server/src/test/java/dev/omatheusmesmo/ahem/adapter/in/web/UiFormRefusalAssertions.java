package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;

/**
 * The refusals of forms about a publication. The subclasses seed the rows, through the repositories on the
 * JVM and through SQL for the packaged application.
 */
abstract class UiFormRefusalAssertions {

    private static final String SESSION_COOKIE = "ahem-session";

    protected record Seeded(UUID id, long version, Instant scheduledAt, String slug) {
    }

    protected abstract Seeded seed(PublicationStatus status);

    protected abstract UUID openTask(UUID publicationId);

    @Test
    void aRefusedEditKeepsTheTypedTextAndNamesTheField() {
        Seeded publication = seed(PublicationStatus.SCHEDULED);
        String session = login();
        String typed = "typed-" + "x".repeat(300);

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("version", Long.toString(publication.version()))
                .formParam("text-0", typed)
                .when().post("/ui/publication/edit")
                .then().statusCode(422)
                .body(containsString(typed))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("exceeds"));
    }

    @Test
    void aStaleEditSaysSomebodyElseChangedItAndKeepsTheSubmittedVersion() {
        Seeded publication = seed(PublicationStatus.SCHEDULED);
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
    void aScheduleWithoutATimeIsRefusedAtTheField() {
        Seeded publication = seed(PublicationStatus.SCHEDULED);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .when().post("/ui/publication/schedule")
                .then().statusCode(422)
                .body(containsString("Enter a date and a time."));
    }

    @Test
    void aSlotInThePastIsShownBesideTheTypedTime() {
        Seeded publication = seed(PublicationStatus.SCHEDULED);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("version", Long.toString(publication.version()))
                .formParam("localDateTime", "2001-02-03T04:05")
                .when().post("/ui/publication/schedule")
                .then().statusCode(422)
                .body(containsString("value=\"2001-02-03T04:05\""))
                .body(containsString("Scheduled time must be in the future"));
    }

    @Test
    void aRefusedMetricKeepsEveryTypedNumber() {
        Seeded publication = seed(PublicationStatus.PUBLISHED);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("series", publication.slug())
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
        Seeded publication = seed(PublicationStatus.SCHEDULED);
        String session = login();
        String slug = publication.slug();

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
        Seeded publication = seed(PublicationStatus.PUBLISHED);
        UUID task = openTask(publication.id());
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id()))
                .formParam("series", publication.slug())
                .formParam("likes", "41")
                .formParam("saves", "-3")
                .when().post("/ui/tasks/" + task + "/metrics")
                .then().statusCode(400)
                .body(containsString("value=\"41\""))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("saves must be a non-negative integer."));
    }

    protected static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }
}
