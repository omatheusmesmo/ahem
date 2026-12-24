package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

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
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UiRoleVisibilityTest {

    private static final Pattern POST_FORM = Pattern.compile("<form[^>]*method=\"post\"[^>]*action=\"([^\"]+)\"");
    private static final Pattern LINK = Pattern.compile("href=\"(/ui/[^\"]*)\"");
    private static final Pattern GET_FORM = Pattern.compile("<form[^>]*method=\"get\"[^>]*action=\"(/ui/[^\"]*)\"");
    private static final List<String> OPEN_TO_A_READER = List.of("/ui/logout", "/ui/access/", "/ui/security/",
            "/ui/settings/password");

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
    void aReaderGetsNoFormThatAnswersForbiddenOnTheirOwnContent() {
        TestUser user = TestUsers.create("approver");
        Instant now = Instant.now();
        String slug = "roles-" + UUID.randomUUID().toString().substring(0, 8);
        Instant slot = Instant.parse("2028-03-10T12:00:00Z");
        Publication scheduled = Rows.across(() -> seed(user, slug, slot, now));
        List<String> pages = List.of("/ui/dashboard", "/ui/tasks?series=" + slug,
                "/ui/calendar?series=" + slug + "&month=2028-03", "/ui/metrics?series=" + slug, "/ui/publications",
                "/ui/publication?id=" + scheduled.id(), "/ui/publication/confirm?id=" + scheduled.id()
                        + "&action=approve&version=" + scheduled.version(),
                "/ui/publications/bulk-confirm?id=" + scheduled.id(), "/ui/accounts", "/ui/access", "/ui/security",
                "/ui/settings", "/ui/agenda?series=" + slug);
        String session = user.signIn();

        List<String> offered = formsOf(session, pages);
        for (String expected : List.of("/complete", "/ui/calendar/reschedule", "/collect", "/ui/publication/schedule",
                "/ui/publications/bulk-approve", "/ui/accounts/app")) {
            assertTrue(offered.stream().anyMatch(action -> action.contains(expected)), expected + " " + offered);
        }

        ApiKeys.asAdmin().contentType("application/json").body(Map.of("role", "reader"))
                .when().put("/api/v1/admin/users/" + user.id() + "/role-ceiling")
                .then().statusCode(200);

        List<String> targets = new ArrayList<>(matches(session, pages, LINK));
        targets.addAll(matches(session, pages, GET_FORM));
        assertTrue(targets.contains("/ui/settings"), targets.toString());
        for (String target : targets.stream().distinct().toList()) {
            int status = given().redirects().follow(false).urlEncodingEnabled(false).cookie(SESSION_COOKIE, session)
                    .when().get(target.replace("&amp;", "&"))
                    .statusCode();
            assertTrue(status != 403, target);
        }

        for (String action : formsOf(session, pages)) {
            assertTrue(OPEN_TO_A_READER.stream().anyMatch(action::startsWith), action);
        }
        given().cookie(SESSION_COOKIE, session).when().get("/ui/dashboard")
                .then().body(containsString("<span class=\"ui-user\">" + user.username() + "</span>"),
                        not(containsString("href=\"/ui/import\"")), not(containsString("Getting started")));
    }

    private Publication seed(TestUser user, String slug, Instant slot, Instant now) {
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), user.id(), Network.X, "ext-" + slug,
                "@" + slug, "Roles", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), user.id(), slug, "Roles series",
                ZoneOffset.UTC));
        Post post = posts.save(user.id(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Roles post",
                LocalDate.of(2028, 3, 10)));
        Publication scheduled = publications.save(draft(user.id(), post.id(), account, now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now));
        Publication published = publications.save(draft(user.id(), post.id(), account, now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now)
                .transitionTo(PublicationStatus.APPROVED, now)
                .transitionTo(PublicationStatus.PUBLISHING, now)
                .published("ext-" + UUID.randomUUID(), "https://x.test/roles", now));
        manualTasks.open(user.id(), published.id(), "CHECK_COMMENTS", "Review comments", "Reply", null);
        return scheduled;
    }

    private static Publication draft(UUID owner, UUID postId, UUID accountId, Instant now) {
        return Publication.draft(UUID.randomUUID(), owner, postId, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body")), now);
    }

    private static List<String> formsOf(String session, List<String> pages) {
        return matches(session, pages, POST_FORM);
    }

    private static List<String> matches(String session, List<String> pages, Pattern pattern) {
        List<String> actions = new ArrayList<>();
        for (String page : pages) {
            String html = given().cookie(SESSION_COOKIE, session).when().get(page)
                    .then().statusCode(200)
                    .extract().asString();
            Matcher form = pattern.matcher(html);
            while (form.find()) {
                actions.add(form.group(1));
            }
        }
        return actions;
    }
}
