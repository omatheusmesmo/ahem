package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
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
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@AcrossOwners
@QuarkusTest
class CalendarWebTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String INVALID_MONTH_NOTICE = "Month must be a year and month, for example 2027-07.";

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Test
    void calendarListsSeededPublication() {
        String slug = "ui-cal-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@cal",
                "Cal", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Calendar seed",
                ZoneId.of("America/Sao_Paulo")));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Cal headline",
                LocalDate.of(2027, 7, 1)));
        Instant slot = ZonedDateTime.of(2027, 7, 15, 10, 0, 0, 0, series.timezone()).toInstant();
        Publication pub = Publication
                .draft(UUID.randomUUID(), Owners.admin(), post.id(), xAccount, PublicationFormat.X_THREAD,
                        false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Calendar body")), now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now);
        publications.save(pub);

        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("series", slug)
                .queryParam("month", "2027-07")
                .when().get("/ui/calendar")
                .then()
                .statusCode(200)
                .body(containsString("Calendar"))
                .body(containsString("Cal headline"));
    }

    @Test
    void rescheduleRefusesAMonthThatIsNotAYearAndMonthAndCarriesTheNoticeEncoded() {
        String session = login();
        String slug = "ui-cal-" + UUID.randomUUID().toString().substring(0, 8);

        ExtractableResponse<Response> refused = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/calendar"))
                .formParam("id", UUID.randomUUID().toString())
                .formParam("series", slug)
                .formParam("month", "2027-07&flash=injected")
                .formParam("localDateTime", "2027-07-15T10:00:00")
                .when().post("/ui/calendar/reschedule")
                .then()
                .extract();

        assertEquals(303, refused.statusCode());
        assertEquals("/ui/calendar?series=" + WebStepUpSupport.encode(slug) + "&flash="
                + WebStepUpSupport.encode(INVALID_MONTH_NOTICE),
                WebStepUpSupport.pathAndQuery(refused.header("Location")));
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
