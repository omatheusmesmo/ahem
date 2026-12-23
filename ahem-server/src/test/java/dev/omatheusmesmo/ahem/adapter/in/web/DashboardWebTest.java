package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
class DashboardWebTest {

    private static final String SESSION_COOKIE = "ahem-session";

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Test
    void dashboardCountsMatchSeededPublications() {
        String slug = "dash-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        Instant slot = now.plusSeconds(7200);
        SocialAccount account = accounts
                .save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "dash",
                        "Dashboard test", AccountStatus.ACTIVE, now, now));
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Dashboard seed",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "post-" + slug, "Seeded headline",
                LocalDate.now().plusDays(3)));

        Publication first = scheduledPublication(post.id(), account.id(), slot, now);
        Publication second = scheduledPublication(post.id(), account.id(), slot.plusSeconds(60), now.plusSeconds(1));
        publications.save(first);
        publications.save(second);

        String session = login().cookie(SESSION_COOKIE);

        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200)
                .body(containsString("data-status=\"SCHEDULED\""))
                .body(containsString("Seeded headline"))
                .body(not(containsString("Next step")))
                .body(containsString("https://github.com/omatheusmesmo/ahem"))
                .body(containsString("AGPL-3.0-only"));
    }

    @Test
    void loginPageLinksToSourceCodeAndLicense() {
        given()
                .when().get("/ui/login")
                .then()
                .statusCode(200)
                .body(containsString("https://github.com/omatheusmesmo/ahem"))
                .body(containsString("AGPL-3.0-only"));
    }

    @Test
    void anonymousDashboardRedirectsToLogin() {
        given().redirects().follow(false)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login"));
    }

    private static Publication scheduledPublication(UUID postId, UUID accountId, Instant slot, Instant now) {
        return Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body")), now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now);
    }

    private static ExtractableResponse<Response> login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();
    }
}
