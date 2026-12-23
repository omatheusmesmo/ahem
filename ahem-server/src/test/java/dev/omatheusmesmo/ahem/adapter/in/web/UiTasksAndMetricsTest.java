package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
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
class UiTasksAndMetricsTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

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

    @Inject
    ManualTaskRepository manualTaskRepository;

    @Inject
    MetricSnapshotRepository snapshots;

    @Test
    void tasksPageGroupsByDayShowsBadgeCompletesDismissesAndSavesLinkedInNumbers() {
        String slug = "ui-tasks-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        ZoneId sp = ZoneId.of("America/Sao_Paulo");

        UUID liAccount = saveAccount(Network.LINKEDIN, slug, now);
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Tasks series", sp));
        Post post1 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "LinkedIn Deck",
                LocalDate.of(2027, 8, 10)));
        Post post2 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 2, "p2", "LinkedIn Video",
                LocalDate.of(2027, 8, 11)));

        Instant day1 = ZonedDateTime.of(2027, 8, 10, 9, 0, 0, 0, sp).toInstant();
        Instant day2 = ZonedDateTime.of(2027, 8, 11, 9, 0, 0, 0, sp).toInstant();

        Publication pub1 = savePublished(post1.id(), liAccount, PublicationFormat.LINKEDIN_DOCUMENT, day1,
                "https://www.linkedin.com/posts/1", now);
        Publication pub2 = savePublished(post2.id(), liAccount, PublicationFormat.LINKEDIN_VIDEO, day2,
                "https://www.linkedin.com/posts/2", now);

        ManualTask linkedInTask = manualTasks.openLinkedInMetrics(Owners.admin(), pub1.id(),
                "https://www.linkedin.com/posts/1");
        ManualTask completeTask = manualTasks.open(Owners.admin(), pub2.id(), "CHECK_COMMENTS", "Review comments",
                "Reply to reader questions", "https://www.linkedin.com/posts/2");
        ManualTask dismissTask = manualTasks.open(Owners.admin(), pub2.id(), "OPTIONAL_TASK", "Optional share",
                "Share in newsletter", null);

        String session = login();

        String html = given().cookie(SESSION_COOKIE, session)
                .queryParam("series", slug)
                .when().get("/ui/tasks")
                .then()
                .statusCode(200)
                .body(containsString("ui-nav-badge"))
                .body(containsString("data-task-day=\"2027-08-10\""))
                .body(containsString("data-task-day=\"2027-08-11\""))
                .body(containsString("Enter LinkedIn numbers"))
                .body(containsString("https://www.linkedin.com/posts/1"))
                .body(containsString("Review comments"))
                .body(containsString("Optional share"))
                .extract().asString();

        String csrf = extractCsrf(html);

        given().cookie(SESSION_COOKIE, session)
                .redirects().follow(false)
                .formParam("csrf-token", csrf)
                .formParam("series", slug)
                .when().post("/ui/tasks/" + completeTask.id() + "/complete")
                .then()
                .statusCode(303);
        assertEquals(ManualTaskStatus.DONE,
                manualTaskRepository.findById(Owners.admin(), completeTask.id()).orElseThrow().status());

        given().cookie(SESSION_COOKIE, session)
                .redirects().follow(false)
                .formParam("csrf-token", csrf)
                .formParam("series", slug)
                .when().post("/ui/tasks/" + dismissTask.id() + "/dismiss")
                .then()
                .statusCode(303);
        assertEquals(ManualTaskStatus.DISMISSED,
                manualTaskRepository.findById(Owners.admin(), dismissTask.id()).orElseThrow().status());

        given().cookie(SESSION_COOKIE, session)
                .redirects().follow(false)
                .formParam("csrf-token", csrf)
                .formParam("series", slug)
                .formParam("impressions", "1500")
                .formParam("likes", "60")
                .formParam("comments", "12")
                .formParam("reposts", "4")
                .formParam("saves", "30")
                .formParam("linkClicks", "15")
                .formParam("profileVisits", "8")
                .formParam("follows", "5")
                .formParam("note", "entered from tasks screen")
                .when().post("/ui/tasks/" + linkedInTask.id() + "/metrics")
                .then()
                .statusCode(303);

        assertEquals(ManualTaskStatus.DONE,
                manualTaskRepository.findById(Owners.admin(), linkedInTask.id()).orElseThrow().status());
        List<MetricSnapshot> saved = snapshots.findByPublication(Owners.admin(), pub1.id());
        assertFalse(saved.isEmpty());
        MetricSnapshot manual = saved.stream().filter(s -> s.source() == MetricSource.MANUAL).findFirst().orElseThrow();
        assertEquals(1500L, manual.values().impressions());
        assertEquals(30L, manual.values().saves());
    }

    @Test
    void agendaPageRendersChecklistAndDownloadsMarkdown() {
        String slug = "ui-agenda-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        ZoneId sp = ZoneId.of("America/Sao_Paulo");

        UUID xAccount = saveAccount(Network.X, slug, now);
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Agenda UI Series", sp));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Agenda Headline",
                LocalDate.of(2027, 9, 5)));
        Instant slot = ZonedDateTime.of(2027, 9, 5, 11, 30, 0, 0, sp).toInstant();
        Publication pub = savePublished(post.id(), xAccount, PublicationFormat.X_THREAD, slot,
                "https://x.com/agenda/status/1", now);
        manualTasks.open(Owners.admin(), pub.id(), "AGENDA_TASK", "Pin thread", "Pin to profile",
                "https://x.com/agenda/status/1");

        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("series", slug)
                .queryParam("lang", "en")
                .when().get("/ui/agenda")
                .then()
                .statusCode(200)
                .body(containsString("Agenda UI Series"))
                .body(containsString("2027-09-05 (Sunday)"))
                .body(containsString("Agenda Headline"))
                .body(containsString("Pin thread"))
                .body(containsString("/ui/agenda/markdown?series=" + slug));

        String markdown = given().cookie(SESSION_COOKIE, session)
                .queryParam("series", slug)
                .queryParam("lang", "en")
                .when().get("/ui/agenda/markdown")
                .then()
                .statusCode(200)
                .contentType(containsString("text/markdown"))
                .header("Content-Disposition", containsString("attachment"))
                .extract().asString();

        assertTrue(markdown.contains("# Agenda UI Series"));
        assertTrue(markdown.contains("Agenda Headline"));
        assertTrue(markdown.contains("Pin thread"));
    }

    @Test
    void metricsPageRendersChartComparisonWarningManualEditAndCsv() {
        String unequalSlug = "ui-metrics-u-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        ZoneId sp = ZoneId.of("America/Sao_Paulo");

        UUID liAccount = saveAccount(Network.LINKEDIN, unequalSlug, now);
        Series unequalSeries = seriesRepository
                .save(new Series(UUID.randomUUID(), Owners.admin(), unequalSlug, "Unequal Series", sp));
        Post p1 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), unequalSeries.id(), 1, "p1", "Doc One",
                LocalDate.of(2026, 10, 1)));
        Post p2 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), unequalSeries.id(), 2, "p2", "Video One",
                LocalDate.of(2026, 10, 2)));
        Post p3 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), unequalSeries.id(), 3, "p3", "Video Two",
                LocalDate.of(2026, 10, 3)));

        Instant t1 = ZonedDateTime.of(2026, 10, 1, 9, 0, 0, 0, sp).toInstant();
        Instant t2 = ZonedDateTime.of(2026, 10, 2, 9, 0, 0, 0, sp).toInstant();
        Instant t3 = ZonedDateTime.of(2026, 10, 3, 9, 0, 0, 0, sp).toInstant();

        Publication pub1 = savePublished(p1.id(), liAccount, PublicationFormat.LINKEDIN_DOCUMENT, t1,
                "https://linkedin.test/m/1", now);
        Publication pub2 = savePublished(p2.id(), liAccount, PublicationFormat.LINKEDIN_VIDEO, t2,
                "https://linkedin.test/m/2", now);
        Publication pub3 = savePublished(p3.id(), liAccount, PublicationFormat.LINKEDIN_VIDEO, t3,
                "https://linkedin.test/m/3", now);

        snapshots.save(Owners.admin(), new MetricSnapshot(UUID.randomUUID(), pub1.id(), t1.plusSeconds(48 * 3600L), 48,
                new MetricValues(1000L, 50L, 5L, 2L, 20L, null, null, null, null, null),
                MetricSource.MANUAL, "manual seed"));
        snapshots.save(Owners.admin(), new MetricSnapshot(UUID.randomUUID(), pub2.id(), t2.plusSeconds(48 * 3600L), 48,
                new MetricValues(2000L, 80L, 8L, 4L, 40L, null, null, null, null, null),
                MetricSource.API, null));
        snapshots.save(Owners.admin(), new MetricSnapshot(UUID.randomUUID(), pub3.id(), t3.plusSeconds(48 * 3600L), 48,
                new MetricValues(1500L, 60L, 6L, 3L, 30L, null, null, null, null, null),
                MetricSource.API, null));

        String session = login();

        String html = given().cookie(SESSION_COOKIE, session)
                .queryParam("series", unequalSlug)
                .when().get("/ui/metrics")
                .then()
                .statusCode(200)
                .body(containsString("data-comparison-warning=\"true\""))
                .body(containsString("Groups have different sizes"))
                .body(containsString("<svg "))
                .body(containsString("aria-hidden=\"true\""))
                .body(containsString("role=\"presentation\""))
                .body(containsString("ui-badge-manual"))
                .body(containsString("1000"))
                .body(containsString("2000"))
                .extract().asString();

        String csrf = extractCsrf(html);

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("series", unequalSlug)
                .formParam("groupBy", "linkedin_format")
                .formParam("impressions", "-10")
                .when().post("/ui/metrics/" + pub1.id() + "/manual")
                .then()
                .statusCode(400)
                .body(containsString("impressions must be a non-negative integer"));

        given().cookie(SESSION_COOKIE, session)
                .redirects().follow(false)
                .formParam("csrf-token", csrf)
                .formParam("series", unequalSlug)
                .formParam("groupBy", "linkedin_format")
                .formParam("impressions", "1250")
                .formParam("saves", "25")
                .formParam("note", "updated inline")
                .when().post("/ui/metrics/" + pub1.id() + "/manual")
                .then()
                .statusCode(303);

        given().cookie(SESSION_COOKIE, session)
                .redirects().follow(false)
                .formParam("csrf-token", csrf)
                .formParam("series", unequalSlug)
                .formParam("groupBy", "linkedin_format")
                .when().post("/ui/metrics/" + pub2.id() + "/collect")
                .then()
                .statusCode(303);

        String csv = given().cookie(SESSION_COOKIE, session)
                .queryParam("series", unequalSlug)
                .when().get("/ui/metrics/csv")
                .then()
                .statusCode(200)
                .contentType(containsString("text/csv"))
                .header("Content-Disposition", containsString("attachment"))
                .extract().asString();

        assertTrue(csv.startsWith("post,network,format,posted_at_brt,linkedin_format,impressions,"));
        assertTrue(csv.contains("1250"));

        String equalSlug = "ui-metrics-e-" + UUID.randomUUID().toString().substring(0, 8);
        Series equalSeries = seriesRepository
                .save(new Series(UUID.randomUUID(), Owners.admin(), equalSlug, "Equal Series", sp));
        Post ep1 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), equalSeries.id(), 1, "ep1", "Equal Doc",
                LocalDate.of(2027, 10, 10)));
        Post ep2 = posts.save(Owners.admin(), new Post(UUID.randomUUID(), equalSeries.id(), 2, "ep2", "Equal Video",
                LocalDate.of(2027, 10, 11)));
        Instant et1 = ZonedDateTime.of(2027, 10, 10, 9, 0, 0, 0, sp).toInstant();
        Instant et2 = ZonedDateTime.of(2027, 10, 11, 9, 0, 0, 0, sp).toInstant();
        Publication epub1 = savePublished(ep1.id(), liAccount, PublicationFormat.LINKEDIN_DOCUMENT, et1,
                "https://linkedin.test/e/1", now);
        Publication epub2 = savePublished(ep2.id(), liAccount, PublicationFormat.LINKEDIN_VIDEO, et2,
                "https://linkedin.test/e/2", now);
        snapshots.save(Owners.admin(), new MetricSnapshot(UUID.randomUUID(), epub1.id(), et1.plusSeconds(48 * 3600L), 48,
                new MetricValues(1000L, 40L, 4L, 2L, 15L, null, null, null, null, null),
                MetricSource.API, null));
        snapshots.save(Owners.admin(), new MetricSnapshot(UUID.randomUUID(), epub2.id(), et2.plusSeconds(48 * 3600L), 48,
                new MetricValues(1000L, 50L, 5L, 3L, 20L, null, null, null, null, null),
                MetricSource.API, null));

        given().cookie(SESSION_COOKIE, session)
                .queryParam("series", equalSlug)
                .when().get("/ui/metrics")
                .then()
                .statusCode(200)
                .body(containsString("data-comparison-group=\"carousel\""))
                .body(containsString("data-comparison-group=\"video\""))
                .body(not(containsString("data-comparison-warning=\"true\"")));
    }

    private UUID saveAccount(Network network, String slug, Instant now) {
        return accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), network, "ext-" + network + "-" + slug,
                "@" + slug, "Test " + network, AccountStatus.ACTIVE, now, now)).id();
    }

    private Publication savePublished(UUID postId, UUID accountId, PublicationFormat format, Instant publishedAt,
            String permalink, Instant now) {
        Publication draft = Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Body")), now)
                .scheduledFor(publishedAt, now)
                .transitionTo(PublicationStatus.SCHEDULED, now)
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(10))
                .published("ext-" + UUID.randomUUID(), permalink, publishedAt);
        return publications.save(draft);
    }

    private static String extractCsrf(String html) {
        Matcher matcher = CSRF_PATTERN.matcher(html);
        assertTrue(matcher.find(), "Expected csrf-token input in rendered HTML");
        return matcher.group(1);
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
