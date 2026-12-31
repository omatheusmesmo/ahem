package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
class CompositionResourceTest {

    private static final String LONG_BODY = "This sentence is part of a long post about the experiment. ".repeat(26);

    @Test
    void oneCompositionBecomesOneDraftPerNetworkAndFollowsTheBase() throws SQLException {
        UUID x = account("X");
        UUID linkedIn = account("LINKEDIN");
        UUID instagram = account("INSTAGRAM");
        String post = post();
        List<String> slides = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            slides.add(upload("slide" + i + ".png", "image/png",
                    MediaFixtures.png(1080, 1080, UUID.randomUUID().toString().getBytes())));
        }
        String pdf = upload("slides.pdf", "application/pdf",
                (new String(MediaFixtures.pdf()) + "%" + UUID.randomUUID()).getBytes());
        List<String> media = new ArrayList<>(slides);
        media.add(pdf);
        Map<String, Object> xTarget = target(x, Map.of());
        String url = "/api/v1/posts/" + post + "/composition";

        editor().body(composition(LONG_BODY, media, xTarget, target(linkedIn, Map.of()),
                target(instagram, Map.of()))).post(url + "/preview").then().statusCode(200)
                .body("publications.format",
                        equalTo(List.of("X_THREAD", "LINKEDIN_DOCUMENT", "INSTAGRAM_CAROUSEL")))
                .body("publications[0].items.size() > 1", equalTo(true))
                .body("publications[0].items.every { it.length <= 280 }", equalTo(true))
                .body("publications[1].items[0].media.mediaAssetId", equalTo(List.of(pdf)))
                .body("publications[1].items[0].text", equalTo(LONG_BODY))
                .body("publications[0].items[0].media", hasSize(11))
                .body("publications[2].items[0].media", hasSize(10))
                .body("findings.findAll { it.severity == 'ERROR' }.field", equalTo(List.of("media")))
                .body("findings.find { it.severity == 'ERROR' }.limit", equalTo(10))
                .body("findings.find { it.severity == 'ERROR' }.found", equalTo(11));
        reader().get(url).then().statusCode(404);

        editor().body(composition(LONG_BODY, media, xTarget, target(linkedIn, Map.of()),
                target(instagram, Map.of()))).put(url).then().statusCode(200).body("revision", equalTo(1));
        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .contentType("application/problem+json")
                .body("findings.find { it.severity == 'ERROR' }.excess", equalTo(1))
                .body("findings.find { it.severity == 'ERROR' }.message", containsString("10 of these 11"))
                .body("refused.accountId", equalTo(List.of(instagram.toString())));
        composed(post).then().body("items", hasSize(0));

        editor().body(Map.of("onlyValid", true)).post(url + "/apply").then().statusCode(200)
                .body("created.accountId", equalTo(List.of(x.toString(), linkedIn.toString())))
                .body("refused.accountId", equalTo(List.of(instagram.toString())));

        xTarget = target(x, Map.of("override", Map.of("text", "s".repeat(200))));
        Map<String, Object> instagramTarget = target(instagram,
                Map.of("override", Map.of("media", slides.subList(0, 10))));
        Map<String, Object> fixed = composition(LONG_BODY, media, xTarget, target(linkedIn, Map.of()),
                instagramTarget);
        editor().header("If-Match", "\"0\"").body(fixed).put(url).then().statusCode(412)
                .contentType("application/problem+json");
        editor().header("If-Match", "\"1\"").body(fixed).put(url).then().statusCode(200).body("revision", equalTo(2));
        reader().get(url).then().statusCode(200)
                .body("targets[2].override.media", equalTo(slides.subList(0, 10)))
                .body("media", equalTo(media));

        String xPublication = apply(url)
                .body("created.accountId", equalTo(List.of(instagram.toString())))
                .body("updated.accountId", equalTo(List.of(x.toString())))
                .body("skipped.reason", equalTo(List.of("unchanged")))
                .extract().path("updated[0].publicationId");
        reader().get("/api/v1/publications/" + xPublication).then().statusCode(200)
                .body("status", equalTo("DRAFT"))
                .body("items", hasSize(1));
        apply(url).body("created", hasSize(0)).body("updated", hasSize(0))
                .body("skipped.reason", equalTo(List.of("unchanged", "unchanged", "unchanged")));

        String instagramPublication = composed(post).then().extract()
                .path("items.find { it.accountId == '" + instagram + "' }.id");
        editor().header("If-Match", "0").body(Map.of("aiGenerated", true))
                .patch("/api/v1/publications/" + instagramPublication).then().statusCode(200);
        editor().body(composition("A new base text.", media, xTarget, target(linkedIn, Map.of()),
                instagramTarget)).put(url).then().statusCode(200);
        apply(url)
                .body("updated.accountId", equalTo(List.of(linkedIn.toString())))
                .body("skipped.reason", equalTo(List.of("unchanged", "customized")));

        String linkedInPublication = composed(post).then().extract()
                .path("items.find { it.accountId == '" + linkedIn + "' }.id");
        editor().body(Map.of("scheduledAt", "2031-05-05T10:00:00Z"))
                .post("/api/v1/publications/" + linkedInPublication + "/schedule").then().statusCode(200);
        editor().body(composition("Another base text.", media, xTarget, target(linkedIn, Map.of())))
                .put(url).then().statusCode(200);
        apply(url)
                .body("updated", hasSize(0))
                .body("skipped.reason", equalTo(List.of("unchanged", "scheduled", "target removed")));

        editor().delete("/api/v1/media/" + pdf).then().statusCode(409).contentType("application/problem+json");
    }

    @Test
    void aLinkedInDocumentIsBuiltFromImageSlides() throws SQLException {
        UUID linkedIn = account("LINKEDIN");
        String post = post();
        List<String> slides = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            slides.add(upload("slide" + i + ".png", "image/png", MediaFixtures.slidePng(1080, 1350)));
        }
        slides.add(upload("wide.png", "image/png", MediaFixtures.slidePng(3000, 300)));
        String url = "/api/v1/posts/" + post + "/composition";
        editor().body(composition("Text", slides, target(linkedIn, Map.of("format", "LINKEDIN_DOCUMENT"))))
                .put(url).then().statusCode(200);

        editor().post(url + "/preview").then().statusCode(200)
                .body("findings.findAll { it.severity == 'ERROR' }", hasSize(0))
                .body("findings.message", hasItem(containsString("a document of 5 pages")))
                .body("publications[0].items[0].media", hasSize(0));
        String publication = apply(url).body("created", hasSize(1)).extract().path("created[0].publicationId");

        String document = documentOf(publication);
        String pdf = new String(reader().get("/api/v1/media/" + document + "/content").then().statusCode(200)
                .contentType("application/pdf").extract().asByteArray(), StandardCharsets.ISO_8859_1);
        assertTrue(pdf.startsWith("%PDF-1.7"));
        assertTrue(pdf.endsWith("%%EOF\n"));
        assertTrue(pdf.contains("/Type /Pages /Count 5 "));
        assertEquals(4, occurrences(pdf, "/MediaBox [0 0 1080 1350]"));
        assertEquals(1, occurrences(pdf, "/MediaBox [0 0 3000 300]"));

        apply(url).body("created", hasSize(0)).body("updated", hasSize(0))
                .body("skipped.reason", equalTo(List.of("unchanged")));
        assertEquals(document, documentOf(publication));
    }

    @Test
    void slidesThatCannotBecomePagesLeaveNoDraftAndNoDocument() throws SQLException {
        UUID linkedIn = account("LINKEDIN");
        byte[] unique = UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII);
        Map<String, byte[]> refused = Map.of("CMYK", MediaFixtures.jpegHeader(4, 1, unique),
                "EXIF orientation", MediaFixtures.jpegHeader(3, 6, unique),
                "pixels", MediaFixtures.png(4000, 4000, unique));
        long documents = builtDocuments();
        for (Map.Entry<String, byte[]> slide : refused.entrySet()) {
            boolean png = "pixels".equals(slide.getKey());
            String id = upload(png ? "slide.png" : "slide.jpg", png ? "image/png" : "image/jpeg", slide.getValue());
            String post = post();
            String url = "/api/v1/posts/" + post + "/composition";
            editor().body(composition("Text", List.of(id), target(linkedIn, Map.of("format", "LINKEDIN_DOCUMENT"))))
                    .put(url).then().statusCode(200);

            editor().post(url + "/preview").then().statusCode(200)
                    .body("findings.find { it.severity == 'ERROR' }.message", containsString(slide.getKey()));
            editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                    .body("findings.find { it.severity == 'ERROR' }.message", containsString(slide.getKey()));
            composed(post).then().body("items", hasSize(0));
            assertEquals(documents, builtDocuments());
        }
    }

    @Test
    void aPngThatCannotBeDecodedIsReportedWhenApplying() throws SQLException {
        UUID linkedIn = account("LINKEDIN");
        long documents = builtDocuments();
        String id = upload("broken.png", "image/png",
                MediaFixtures.png(1080, 1350, UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII)));
        String post = post();
        String url = "/api/v1/posts/" + post + "/composition";
        editor().body(composition("Text", List.of(id), target(linkedIn, Map.of("format", "LINKEDIN_DOCUMENT"))))
                .put(url).then().statusCode(200);

        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .body("findings.find { it.severity == 'ERROR' }.message", containsString("broken.png"));
        composed(post).then().body("items", hasSize(0));
        assertEquals(documents, builtDocuments());
    }

    @Test
    void aRefusedApplyBuildsNoDocumentForTheOtherTargets() throws SQLException {
        UUID linkedIn = account("LINKEDIN");
        UUID x = account("X");
        String slide = upload("slide.png", "image/png", MediaFixtures.slidePng(1080, 1350));
        String post = post();
        String url = "/api/v1/posts/" + post + "/composition";
        editor().body(composition("Text", List.of(slide), target(linkedIn, Map.of("format", "LINKEDIN_DOCUMENT")),
                target(x, Map.of("scheduledAt", "2020-01-01T00:00:00Z")))).put(url).then().statusCode(200);
        long documents = builtDocuments();

        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .body("refused.accountId", equalTo(List.of(x.toString())));

        composed(post).then().body("items", hasSize(0));
        assertEquals(documents, builtDocuments());
    }

    @Test
    void aPastTimeOrASecondAccountOfANetworkIsRefused() throws SQLException {
        UUID first = account("X");
        UUID second = account("X");
        String url = "/api/v1/posts/" + post() + "/composition";

        editor().body(composition("Text", List.of(), target(first, Map.of("scheduledAt", "2020-01-01T00:00:00Z"))))
                .put(url).then().statusCode(200);
        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .body("findings.find { it.field == 'scheduledAt' }.message", containsString("2020-01-01T00:00:00Z"));

        editor().body(composition("Text", List.of(), target(first, Map.of()))).put(url).then().statusCode(200);
        editor().post(url + "/preview").then().statusCode(200).body("publications[0].items.text", equalTo(List.of("Text")));
        apply(url).body("created", hasSize(1));
        editor().body(composition("Text", List.of(), target(second, Map.of()))).put(url).then().statusCode(200);
        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .body("findings.message", hasItem(containsString("cancel it first")));
        reader().get(url).then().statusCode(200);
    }

    @Test
    void anUnknownFormatOfATargetNamesTheAcceptedOnes() throws SQLException {
        UUID x = account("X");

        editor().body(composition("Text", List.of(), target(x, Map.of("format", "TELEGRAM"))))
                .put("/api/v1/posts/" + post() + "/composition")
                .then().statusCode(422)
                .body("detail", containsString("Invalid format: TELEGRAM. Accepted values: X_THREAD,"));
    }

    @Test
    void formatsServeTheLimitsAndRolesApply() {
        reader().get("/api/v1/formats").then().statusCode(200)
                .body("find { it.format == 'X_THREAD' }.maxText", equalTo(280))
                .body("find { it.format == 'X_THREAD' }.urlWeight", equalTo(23))
                .body("find { it.format == 'INSTAGRAM_CAROUSEL' }.maxMedia", equalTo(10))
                .body("find { it.format == 'YOUTUBE_VIDEO' }.maxTitle", equalTo(100));
        reader().contentType(ContentType.JSON).body(composition("Text", List.of()))
                .put("/api/v1/posts/" + UUID.randomUUID() + "/composition")
                .then().statusCode(403);
        editor().body(composition("Text", Collections.nCopies(21,
                UUID.randomUUID().toString()))).put("/api/v1/posts/" + UUID.randomUUID() + "/composition")
                .then().statusCode(400).contentType("application/problem+json");
    }

    private static String documentOf(String publication) {
        return reader().get("/api/v1/publications/" + publication).then().statusCode(200)
                .extract().path("items[0].media[0].mediaAssetId");
    }

    private long builtDocuments() throws SQLException {
        try (Connection db = database();
                PreparedStatement count = db.prepareStatement(
                        "select count(*) from media_asset where original_filename = 'slides.pdf'");
                ResultSet result = count.executeQuery()) {
            result.next();
            return result.getLong(1);
        }
    }

    private static int occurrences(String text, String part) {
        return (text.length() - text.replace(part, "").length()) / part.length();
    }

    private static ValidatableResponse apply(String url) {
        return editor().body(Map.of()).post(url + "/apply").then().statusCode(200);
    }

    private static Response composed(String post) {
        return reader().queryParam("size", 100).queryParam("series", seriesOf(post)).get("/api/v1/publications");
    }

    private static final Map<String, String> SERIES = new HashMap<>();

    private static String seriesOf(String post) {
        return SERIES.get(post);
    }

    private static String post() {
        String slug = "composed-" + UUID.randomUUID().toString().substring(0, 8);
        editor().body(Map.of("slug", slug, "title", "Series")).post("/api/v1/series").then().statusCode(201);
        String id = editor().body(Map.of("ordinal", 1, "slug", "p1", "title", "The title of the post"))
                .post("/api/v1/series/" + slug + "/posts").then().statusCode(201).extract().path("id");
        SERIES.put(id, slug);
        return id;
    }

    @SafeVarargs
    private static Map<String, Object> composition(String body, List<String> media, Map<String, Object>... targets) {
        return Map.of("body", body, "media", media, "targets", List.of(targets));
    }

    private static Map<String, Object> target(UUID account, Map<String, Object> more) {
        Map<String, Object> target = new HashMap<>(more);
        target.put("accountId", account.toString());
        return target;
    }

    private static RequestSpecification editor() {
        return ApiKeys.withKey(ApiKeys.secretWith("editor")).contentType(ContentType.JSON);
    }

    private static RequestSpecification reader() {
        return ApiKeys.withKey(ApiKeys.secretWith("reader"));
    }

    private static String upload(String name, String contentType, byte[] bytes) {
        return ApiKeys.withKey(ApiKeys.secretWith("editor")).multiPart("file", name, bytes, contentType)
                .post("/api/v1/media").then().statusCode(201).extract().path("id");
    }

    private UUID account(String network) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection db = database();
                PreparedStatement insert = db.prepareStatement(
                        "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                                + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, network);
            insert.setString(3, "ext-" + id);
            insert.setString(4, "@" + id);
            insert.setTimestamp(5, Timestamp.from(Instant.now()));
            insert.setTimestamp(6, Timestamp.from(Instant.now()));
            insert.executeUpdate();
        }
        return id;
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }
}
