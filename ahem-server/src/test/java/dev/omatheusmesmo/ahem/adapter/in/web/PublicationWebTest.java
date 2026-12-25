package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TenantRows;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@AcrossOwners
@QuarkusTest
class PublicationWebTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern DOWNLOAD_PDF = Pattern.compile("<a href=\"([^\"]+)\">Download PDF</a>");

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationService publicationService;

    @Test
    void listSupportsFilterAndPaging() {
        String slug = "ui-list-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        seedSeriesWithPost(slug, now);
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("status", "SCHEDULED")
                .queryParam("series", slug)
                .when().get("/ui/publications")
                .then()
                .statusCode(200)
                .body(containsString("Publications"))
                .body(containsString("Seeded headline"));
    }

    @Test
    void detailSaysThatTheFileOfPurgedMediaWasRemoved() throws SQLException {
        String slug = "ui-purged-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.LINKEDIN,
                "ext-li-" + slug, "@li", "LinkedIn", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "UI purged",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Headline",
                LocalDate.now().plusDays(2)));
        UUID pdfId = uploadPdf();
        Publication publication = publications.save(linkedInDocument(post.id(), account, pdfId, now));
        TenantRows.execute("update media_asset set purged_at = now() where id = '" + pdfId + "'");

        given().cookie(SESSION_COOKIE, login())
                .queryParam("id", publication.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString("File removed after publishing"))
                .body(not(containsString("Download PDF")));
    }

    @Test
    void detailShowsXLengthAndLinkedInDocumentTitle() {
        String slug = "ui-detail-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-x-" + slug, "@x",
                "X", AccountStatus.ACTIVE, now, now)).id();
        UUID liAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.LINKEDIN, "ext-li-" + slug,
                "@li", "LinkedIn", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "UI detail",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Headline",
                LocalDate.now().plusDays(2)));

        String xText = "a".repeat(100);
        Publication xPub = publications.save(scheduledX(post.id(), xAccount, xText, now));
        UUID pdfId = uploadPdf();
        Publication liPub = publications.save(linkedInDocument(post.id(), liAccount, pdfId, now));
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", xPub.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString(xText))
                .body(containsString("X length: 100"));

        String documentPage = given().cookie(SESSION_COOKIE, session)
                .queryParam("id", liPub.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString("Doc title for LinkedIn"))
                .body(containsString("application/pdf"))
                .extract().asString();
        Matcher download = DOWNLOAD_PDF.matcher(documentPage);
        assertTrue(download.find(), documentPage);
        given().cookie(SESSION_COOKIE, session)
                .when().get(download.group(1))
                .then()
                .statusCode(200)
                .contentType("application/pdf");
    }

    @Test
    void detailOffersTheDocumentBuiltFromImageSlidesForDownload() {
        String slug = "ui-slides-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID owner = Owners.freshAdmin();
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), owner, Network.LINKEDIN, "ext-li-" + slug,
                "@li", "LinkedIn", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), owner, slug, "UI slides",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(owner, new Post(UUID.randomUUID(), series.id(), 1, "p1", "Slides headline",
                LocalDate.now().plusDays(2)));
        String publication = composeDocumentFromSlides(post.id(), account,
                List.of(uploadSlide(), uploadSlide()));
        String session = login();

        String page = given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication)
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .extract().asString();
        Matcher download = DOWNLOAD_PDF.matcher(page);
        assertTrue(download.find(), page);
        byte[] document = given().cookie(SESSION_COOKIE, session)
                .when().get(download.group(1))
                .then()
                .statusCode(200)
                .contentType("application/pdf")
                .extract().asByteArray();
        assertTrue(new String(document, StandardCharsets.ISO_8859_1).startsWith("%PDF"));
    }

    @Test
    void approveConfirmPageShowsAiDisclosure() {
        String slug = "ui-confirm-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@c",
                "Confirm", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Confirm series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Confirm headline",
                LocalDate.now().plusDays(1)));
        Publication publication = publications.save(scheduledX(post.id(), xAccount, "Body", now));
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .queryParam("action", "approve")
                .queryParam("version", publications.findByIdAcrossOwners(publication.id()).orElseThrow().version())
                .when().get("/ui/publication/confirm")
                .then()
                .statusCode(200)
                .body(containsString("Confirm approve"))
                .body(containsString("AI disclosure"));
    }

    @Test
    void youtubeConfirmPageShowsExactTermsNoticeAndMadeForKidsSetting() {
        String slug = "ui-yt-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID ytAccount = accounts
                .save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.YOUTUBE, "ext-" + slug, "@yt",
                        "YouTube", AccountStatus.ACTIVE, now, now))
                .id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "YT series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "YT headline",
                LocalDate.now().plusDays(1)));
        Publication publication = publications.save(
                Publication
                        .draft(UUID.randomUUID(), Owners.admin(), post.id(), ytAccount,
                                PublicationFormat.YOUTUBE_SHORT, false,
                                List.of(new PublicationItem(UUID.randomUUID(), 0, "YT Title", "YT desc")), now)
                        .withMadeForKids(false, now)
                        .scheduledFor(now.plusSeconds(3600), now)
                        .transitionTo(PublicationStatus.SCHEDULED, now));
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString("Made for Kids: no"));

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .queryParam("action", "approve")
                .queryParam("version", publications.findByIdAcrossOwners(publication.id()).orElseThrow().version())
                .when().get("/ui/publication/confirm")
                .then()
                .statusCode(200)
                .body(containsString("By clicking 'upload,' you certify that the content you are uploading"))
                .body(containsString("https://www.youtube.com/t/terms"))
                .body(containsString("selfDeclaredMadeForKids"));

        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString("Schedule and approve"))
                .body(containsString("By clicking 'upload,' you certify"))
                .body(containsString("name=\"madeForKidsAck\" value=\"true\" required"));
    }

    @Test
    void approveConfirmationChangesStatusAndCalendarBlocksSecondSameDay() {
        String slug = "ui-approve-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@ap",
                "Approve", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Approve series",
                ZoneId.of("America/Sao_Paulo")));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Approve headline",
                LocalDate.of(2027, 6, 1)));

        Instant slot1 = ZonedDateTime.of(2027, 6, 1, 9, 0, 0, 0, series.timezone()).toInstant();
        Instant slot2 = ZonedDateTime.of(2027, 6, 1, 10, 0, 0, 0, series.timezone()).toInstant();
        Publication first = publications.save(scheduledFor(post.id(), xAccount, "First", slot1, now));
        Publication second = publications.save(scheduledFor(post.id(), xAccount, "Second", slot2, now));

        assertThrows(
                CalendarViolationException.class,
                () -> publicationService.approve(Owners.admin(), second.id(), false, second.version()));
        assertEquals(PublicationStatus.SCHEDULED, publications.findByIdAcrossOwners(second.id()).orElseThrow().status());

        String session = login();
        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", second.id())
                .queryParam("action", "approve")
                .queryParam("version", publications.findByIdAcrossOwners(second.id()).orElseThrow().version())
                .when().get("/ui/publication/confirm")
                .then()
                .statusCode(200)
                .body(containsString("Confirm approve"));
    }

    @Test
    void approvingAVersionThatIsNoLongerShownChangesNothing() {
        String slug = "ui-stale-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@st",
                "Stale", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Stale series",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Stale headline",
                LocalDate.now().plusDays(1)));
        Publication publication = publications.save(scheduledX(post.id(), xAccount, "Body", now));
        long shown = publications.findByIdAcrossOwners(publication.id()).orElseThrow().version();
        publicationService.update(Owners.admin(), publication.id(), shown, null, null,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Changed by someone else")));
        String session = login();
        String csrf = WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + publication.id());

        for (String action : List.of("approve", "publish_now")) {
            given().cookie(SESSION_COOKIE, session)
                    .queryParam("id", publication.id())
                    .queryParam("action", action)
                    .queryParam("version", shown)
                    .when().get("/ui/publication/confirm")
                    .then().statusCode(409);
            given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .formParam("csrf-token", csrf)
                    .formParam("id", publication.id().toString())
                    .formParam("action", action)
                    .formParam("version", Long.toString(shown))
                    .when().post("/ui/publication")
                    .then().statusCode(409);
        }
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", publication.id().toString())
                .formParam("reviewed", publication.id() + ":" + shown)
                .when().post("/ui/publications/bulk-approve")
                .then().statusCode(409);

        assertEquals(PublicationStatus.SCHEDULED,
                publications.findByIdAcrossOwners(publication.id()).orElseThrow().status());
    }

    @Test
    void schedulingAsApproverShowsTheCalendarRefusalAndOffersTheOverride() {
        String slug = "ui-schedule-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@sc",
                "Schedule", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "Schedule series",
                ZoneId.of("America/Sao_Paulo")));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Schedule headline",
                LocalDate.of(2031, 6, 2)));
        publications.save(scheduledFor(post.id(), xAccount, "First",
                ZonedDateTime.of(2031, 6, 2, 9, 0, 0, 0, series.timezone()).toInstant(), now));
        Publication second = publications.save(scheduledFor(post.id(), xAccount, "Second",
                ZonedDateTime.of(2031, 6, 9, 10, 0, 0, 0, series.timezone()).toInstant(), now));
        Publication stored = publications.findByIdAcrossOwners(second.id()).orElseThrow();
        String session = login();
        String csrf = WebStepUpSupport.csrfFrom(session, "/ui/publication?id=" + second.id());

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", second.id().toString())
                .formParam("version", Long.toString(stored.version()))
                .formParam("localDateTime", "2031-06-02T10:00")
                .when().post("/ui/publication/schedule")
                .then()
                .statusCode(409)
                .body(containsString("Schedule and approve with calendar override"));
        Publication refused = publications.findByIdAcrossOwners(second.id()).orElseThrow();
        assertEquals(PublicationStatus.SCHEDULED, refused.status());
        assertEquals(stored.scheduledAt(), refused.scheduledAt());

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", second.id().toString())
                .formParam("version", Long.toString(stored.version()))
                .formParam("localDateTime", "2031-06-02T10:00")
                .formParam("force", "true")
                .when().post("/ui/publication/schedule")
                .then()
                .statusCode(303);
        assertEquals(PublicationStatus.APPROVED,
                publications.findByIdAcrossOwners(second.id()).orElseThrow().status());
    }

    @Test
    void linkedInPostShowsAndEditsTheAltTextOfEachImage() {
        String slug = "ui-li-post-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        UUID account = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.LINKEDIN, "ext-" + slug,
                "@li", "LinkedIn", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "UI post",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Image post",
                LocalDate.now().plusDays(2)));
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, null, "Commentary", List.of(
                new PublicationItemMedia(uploadPng(), 0, MediaRole.PRIMARY, "First image"),
                new PublicationItemMedia(uploadPng(), 1, MediaRole.PRIMARY)));
        Publication publication = publications.save(Publication
                .draft(UUID.randomUUID(), Owners.admin(), post.id(), account, PublicationFormat.LINKEDIN_POST, false,
                        List.of(item), now)
                .scheduledFor(now.plusSeconds(7200), now)
                .transitionTo(PublicationStatus.SCHEDULED, now));
        String session = login();

        String edit = given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .when().get("/ui/publication/edit")
                .then()
                .statusCode(200)
                .body(containsString("name=\"altText-0-0\""))
                .body(containsString("name=\"altText-0-1\""))
                .body(containsString("First image"))
                .extract().asString();
        assertFalse(edit.contains("name=\"altText-0\""));

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session,
                        "/ui/publication/edit?id=" + publication.id()))
                .formParam("id", publication.id().toString())
                .formParam("version", publications.findByIdAcrossOwners(publication.id()).orElseThrow().version())
                .formParam("text-0", "New commentary\r\nSecond line")
                .formParam("altText-0-0", "First image")
                .formParam("altText-0-1", "Second image")
                .when().post("/ui/publication/edit")
                .then().statusCode(303);

        PublicationItem saved = publications.findByIdAcrossOwners(publication.id()).orElseThrow().items().getFirst();
        assertEquals("New commentary\nSecond line", saved.text());
        assertEquals(List.of("First image", "Second image"),
                saved.media().stream().map(PublicationItemMedia::altText).toList());
        given().cookie(SESSION_COOKIE, session)
                .queryParam("id", publication.id())
                .when().get("/ui/publication")
                .then()
                .statusCode(200)
                .body(containsString("LinkedIn post"))
                .body(containsString("Alt text: Second image"));
    }

    private UUID uploadPng() {
        byte[] png = MediaFixtures.png(32, 32, UUID.randomUUID().toString().getBytes());
        return UUID.fromString(ApiKeys.asAdmin()
                .multiPart("file", "image.png", png, "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id"));
    }

    private UUID uploadSlide() {
        return UUID.fromString(ApiKeys.asAdmin()
                .multiPart("file", "slide.png", MediaFixtures.slidePng(1080, 1350), "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id"));
    }

    private static String composeDocumentFromSlides(UUID postId, UUID accountId, List<UUID> slides) {
        String url = "/api/v1/posts/" + postId + "/composition";
        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of("body", "Document commentary", "media", slides,
                        "targets", List.of(Map.of("accountId", accountId, "format", "LINKEDIN_DOCUMENT"))))
                .when().put(url)
                .then().statusCode(200);
        return ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body(Map.of())
                .when().post(url + "/apply")
                .then()
                .statusCode(200)
                .extract().path("created[0].publicationId");
    }

    private static Publication scheduledX(UUID postId, UUID accountId, String text, Instant now) {
        return scheduledFor(postId, accountId, text, now.plusSeconds(3600), now);
    }

    private static Publication scheduledFor(
            UUID postId, UUID accountId, String text, Instant slot, Instant now) {
        return Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, text)), now)
                .scheduledFor(slot, now)
                .transitionTo(PublicationStatus.SCHEDULED, now);
    }

    private Publication linkedInDocument(UUID postId, UUID accountId, UUID pdfId, Instant now) {
        PublicationItem item = new PublicationItem(
                UUID.randomUUID(),
                0,
                "Doc title for LinkedIn",
                "Document commentary",
                List.of(new PublicationItemMedia(pdfId, 0, MediaRole.PRIMARY)));
        Publication pub = Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId,
                PublicationFormat.LINKEDIN_DOCUMENT,
                false, List.of(item), now);
        return publications.save(pub.scheduledFor(now.plusSeconds(7200), now).transitionTo(PublicationStatus.SCHEDULED, now));
    }

    private UUID uploadPdf() {
        byte[] tail = UUID.randomUUID().toString().getBytes();
        byte[] pdf = MediaFixtures.pdf();
        byte[] unique = new byte[pdf.length + tail.length];
        System.arraycopy(pdf, 0, unique, 0, pdf.length);
        System.arraycopy(tail, 0, unique, pdf.length, tail.length);
        return UUID.fromString(ApiKeys.asAdmin()
                .multiPart("file", "deck.pdf", unique, "application/pdf")
                .when().post("/api/v1/media")
                .then()
                .statusCode(201)
                .extract().path("id"));
    }

    private void seedSeriesWithPost(String slug, Instant now) {
        UUID xAccount = accounts.save(new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.X, "ext-" + slug, "@seed",
                "Seed", AccountStatus.ACTIVE, now, now)).id();
        Series series = seriesRepository.save(new Series(UUID.randomUUID(), Owners.admin(), slug, "UI list",
                ZoneId.of(Series.DEFAULT_TIMEZONE)));
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "p1", "Seeded headline",
                LocalDate.now().plusDays(1)));
        publications.save(scheduledX(post.id(), xAccount, "Body", now));
    }

    private static String login() {
        ExtractableResponse<Response> response = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();
        return response.detailedCookie(SESSION_COOKIE).getValue();
    }
}
