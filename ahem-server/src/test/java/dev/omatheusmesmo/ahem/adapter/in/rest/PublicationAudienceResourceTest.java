package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.domain.AudienceNotApplicableException;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
class PublicationAudienceResourceTest {

    @Test
    void createAndUpdateRefuseTheAudienceOfAnotherNetwork() throws SQLException {
        UUID x = account("X");

        refused(editor().body(publication(x, "X_THREAD", List.of(Map.of("position", 0, "text", "Kids")), false))
                .post("/api/v1/publications").then());

        String id = editor().body(publication(x, "X_THREAD", List.of(Map.of("position", 0, "text", "Kids")), null))
                .post("/api/v1/publications").then().statusCode(201).body("madeForKids", nullValue())
                .extract().path("id");
        refused(editor().header("If-Match", "\"0\"").body(Map.of("madeForKids", true))
                .patch("/api/v1/publications/" + id).then());
        editor().get("/api/v1/publications/" + id).then().statusCode(200)
                .body("version", equalTo(0))
                .body("madeForKids", nullValue());
    }

    @Test
    void createAndUpdateStoreTheAudienceOfAYouTubePublication() throws SQLException {
        UUID youTube = account("YOUTUBE");
        String video = editor().contentType(ContentType.MULTIPART)
                .multiPart("file", "short.mp4", MediaFixtures.mp4Header(1080, 1920, 1000,
                        15_000 + (int) (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % 165_000)), "video/mp4")
                .post("/api/v1/media").then().statusCode(201).extract().path("id");
        List<Map<String, Object>> items = List.of(Map.of("position", 0, "title", "Short", "text", "Description",
                "media", List.of(Map.of("mediaAssetId", video, "position", 0, "role", "PRIMARY"))));

        String id = editor().body(publication(youTube, "YOUTUBE_SHORT", items, false))
                .post("/api/v1/publications").then().statusCode(201).body("madeForKids", equalTo(false))
                .extract().path("id");
        editor().header("If-Match", "\"0\"").body(Map.of("madeForKids", true))
                .patch("/api/v1/publications/" + id).then().statusCode(200).body("madeForKids", equalTo(true));
    }

    @Test
    void aCompositionReportsTheAudienceOfATargetOnAnotherNetwork() throws SQLException {
        UUID x = account("X");
        String slug = "audience-" + UUID.randomUUID().toString().substring(0, 8);
        editor().body(Map.of("slug", slug, "title", "Series")).post("/api/v1/series").then().statusCode(201);
        String post = editor().body(Map.of("ordinal", 1, "slug", "p1", "title", "Post"))
                .post("/api/v1/series/" + slug + "/posts").then().statusCode(201).extract().path("id");
        String url = "/api/v1/posts/" + post + "/composition";

        editor().body(Map.of("body", "Text", "targets", List.of(Map.of("accountId", x, "madeForKids", false))))
                .put(url).then().statusCode(200);
        editor().body(Map.of()).post(url + "/apply").then().statusCode(422)
                .body("findings.findAll { it.field == 'madeForKids' }.message",
                        contains(AudienceNotApplicableException.RULE));

        editor().body(Map.of("body", "Text", "targets", List.of(Map.of("accountId", x))))
                .put(url).then().statusCode(200);
        editor().body(Map.of()).post(url + "/apply").then().statusCode(200).body("created", hasSize(1));
    }

    @Test
    void aKitImportRefusesTheAudienceOfAnotherNetworkAndNamesTheFolder() throws SQLException {
        UUID x = account("X");
        Map<String, Object> descriptor = Map.of(
                "series", Map.of("slug", "kit-" + UUID.randomUUID().toString().substring(0, 8), "title", "Kit"),
                "accounts", List.of(Map.of("network", "x", "handle", "@" + x)),
                "posts", List.of(Map.of("kitFolder", "01", "ordinal", 1, "slug", "p1", "title", "Kit",
                        "publications", List.of(Map.of("kitFolder", "1-x", "format", "X_THREAD", "madeForKids", false,
                                "items", List.of(Map.of("position", 0, "text", "Kit")))))));

        refused(editor().body(Map.of("descriptor", descriptor, "startDate", "2027-03-01"))
                .post("/api/v1/kits/import").then())
                .body("detail", containsString("1-x"));
    }

    private static ValidatableResponse refused(ValidatableResponse response) {
        return response.statusCode(400)
                .contentType("application/problem+json")
                .body("type", equalTo(ProblemType.INVALID_REQUEST.uri().toString()))
                .body("violations.field", contains(AudienceNotApplicableException.FIELD));
    }

    private static Map<String, Object> publication(UUID account, String format, List<Map<String, Object>> items,
            Boolean madeForKids) {
        return madeForKids == null
                ? Map.of("accountId", account, "format", format, "items", items)
                : Map.of("accountId", account, "format", format, "items", items, "madeForKids", madeForKids);
    }

    private static RequestSpecification editor() {
        return ApiKeys.withKey(ApiKeys.secretWith("editor")).contentType(ContentType.JSON);
    }

    private UUID account(String network) throws SQLException {
        UUID id = UUID.randomUUID();
        UUID owner = Owners.freshAdmin();
        try (Connection db = database();
                PreparedStatement insert = db.prepareStatement(
                        "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                                + " values (?, ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            insert.setObject(1, owner);
            insert.setObject(2, id);
            insert.setString(3, network);
            insert.setString(4, "ext-" + id);
            insert.setString(5, "@" + id);
            insert.setTimestamp(6, Timestamp.from(Instant.now()));
            insert.setTimestamp(7, Timestamp.from(Instant.now()));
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
