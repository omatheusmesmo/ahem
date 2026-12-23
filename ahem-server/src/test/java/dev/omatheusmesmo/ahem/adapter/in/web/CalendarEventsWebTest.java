package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

@AcrossOwners
@QuarkusTest
class CalendarEventsWebTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Test
    void anEventCloseToMidnightSitsOnItsDayInTheSeriesTimeZone() {
        String slug = seed("Late night", LocalDateTime.of(2027, 7, 31, 23, 30));

        String july = page(slug, "2027-07");
        String august = page(slug, "2027-08");

        String lastDay = cell(july, "2027-07-31");
        assertTrue(lastDay.contains("23:30 Late night"), lastDay);
        assertTrue(lastDay.contains("X · Scheduled"), lastDay);
        assertTrue(lastDay.contains("<summary aria-label=\"Move Late night on X\">Move</summary>"), lastDay);
        assertTrue(lastDay.contains("name=\"localDateTime\" value=\"2027-07-31T23:30\""), lastDay);
        assertFalse(july.contains("No publications this month."), july);
        assertFalse(august.contains("Late night</a>"), august);
    }

    @Test
    void anEventRightAfterMidnightBelongsToTheNewDay() {
        String slug = seed("Early bird", LocalDateTime.of(2028, 3, 1, 0, 5));

        String march = page(slug, "2028-03");
        String february = page(slug, "2028-02");

        assertTrue(cell(march, "2028-03-01").contains("00:05 Early bird"), march);
        assertFalse(february.contains("Early bird</a>"), february);
    }

    @Test
    void theNetworkFilterHidesTheOtherNetworks() {
        String slug = seed("Filtered out", LocalDateTime.of(2027, 7, 15, 10, 0));

        String html = given().cookie(SESSION_COOKIE, login())
                .queryParam("series", slug)
                .queryParam("month", "2027-07")
                .queryParam("network", "LINKEDIN")
                .when().get("/ui/calendar")
                .then().statusCode(200).extract().asString();

        assertFalse(html.contains("Filtered out</a>"), html);
        assertTrue(html.contains("No publications this month."), html);
    }

    private String seed(String title, LocalDateTime slot) {
        String slug = "ui-grid-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@grid",
                "Grid", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Grid seed", ZONE));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", title,
                LocalDate.from(slot)));
        publications.save(Publication
                .draft(UUID.randomUUID(), Owners.admin(), post.id(), account, PublicationFormat.X_THREAD, false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body")), now)
                .scheduledFor(series.instantAt(slot), now)
                .transitionTo(PublicationStatus.SCHEDULED, now));
        return slug;
    }

    private static String cell(String html, String date) {
        Matcher cell = Pattern.compile("<td role=\"cell\"[^>]*>((?:(?!</td>).)*?datetime=\"" + date + "\".*?)</td>",
                Pattern.DOTALL).matcher(html);
        assertTrue(cell.find(), html);
        return cell.group(1);
    }

    private static String page(String slug, String month) {
        return given().cookie(SESSION_COOKIE, login())
                .queryParam("series", slug)
                .queryParam("month", month)
                .when().get("/ui/calendar")
                .then().statusCode(200).extract().asString();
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
