package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class WebFontsTest {

    private static final String FONTS_STYLESHEET = "/ui/assets/fonts.css";
    private static final Pattern CSS_URL = Pattern.compile("url\\([\"']?([^\"')]+)[\"']?\\)");

    @Test
    void anonymousVisitorGetsEveryFontTheSignInPageAsksFor() {
        given().when().get("/ui/login")
                .then()
                .statusCode(200)
                .body(containsString("href=\"" + FONTS_STYLESHEET + "\""));

        List<String> stylesheets = urlsOf(FONTS_STYLESHEET);
        assertEquals(3, stylesheets.size(), "one stylesheet per typeface");

        for (String stylesheet : stylesheets) {
            List<String> files = urlsOf(stylesheet);
            assertFalse(files.isEmpty(), stylesheet + " names no font file");
            for (String file : files) {
                given().when().get(URI.create(stylesheet).resolve(file).getPath())
                        .then()
                        .statusCode(200);
            }
        }
    }

    private static List<String> urlsOf(String stylesheet) {
        String css = given().when().get(stylesheet)
                .then()
                .statusCode(200)
                .contentType(containsString("text/css"))
                .extract().asString();
        return CSS_URL.matcher(css).results().map(match -> match.group(1)).toList();
    }
}
