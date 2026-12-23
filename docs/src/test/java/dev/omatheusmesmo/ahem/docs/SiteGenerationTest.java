package dev.omatheusmesmo.ahem.docs;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkiverse.roq.testing.RoqAndRoll;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * Generates the whole site and checks it the way a reader would reach it. The menu check is what keeps
 * {@code data/menu.yml} honest: an entry that points to a page that was not generated fails the build.
 */
@QuarkusTest
@RoqAndRoll
class SiteGenerationTest {

    @Inject
    @Named("menu")
    JsonObject menu;

    @Test
    void everyMenuEntryPointsToAGeneratedPage() {
        List<JsonObject> entries = new ArrayList<>();
        collect(menu.getJsonArray("items"), entries);
        assertFalse(entries.isEmpty(), "data/menu.yml has no entries");
        for (JsonObject entry : entries) {
            String title = entry.getString("title");
            given()
                    .when().get(entry.getString("url"))
                    .then()
                    .statusCode(200)
                    .body(containsString("<h1>" + title + "</h1>"));
        }
    }

    @Test
    void landingPageLinksIntoTheSections() {
        given()
                .when().get("/")
                .then()
                .statusCode(200)
                .body(containsString("href=\"/docs/getting-started/\""));
    }

    @Test
    void documentationRootListsTheSections() {
        given()
                .when().get("/docs/")
                .then()
                .statusCode(200)
                .body(containsString("href=\"/docs/getting-started/\""));
    }

    @Test
    void agentSkillPageShowsThePackagedSkill() {
        given()
                .when().get("/docs/cli/agent-skill/")
                .then()
                .statusCode(200)
                .body(containsString("The rule above all others"))
                .body(containsString("# Content kit layout"));
    }

    @Test
    void indexesAreGenerated() {
        given().when().get("/sitemap.xml").then().statusCode(200).body(containsString("/docs/self-hosting/"));
        given().when().get("/search-index.json").then().statusCode(200).body(containsString("Kit format"));
        given().when().get("/llms.txt").then().statusCode(200).body(containsString("Ahem"));
        given().when().get("/llms-full.txt").then().statusCode(200).body(containsString("Ahem"));
    }

    private static void collect(JsonArray items, List<JsonObject> entries) {
        if (items == null) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            JsonObject entry = items.getJsonObject(i);
            entries.add(entry);
            collect(entry.getJsonArray("children"), entries);
        }
    }
}
