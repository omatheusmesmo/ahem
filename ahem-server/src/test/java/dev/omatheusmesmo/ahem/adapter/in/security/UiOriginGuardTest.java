package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import java.net.URL;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UiOriginGuardTest {

    @TestHTTPResource("/ui/login")
    URL loginPage;

    @Test
    void crossSiteSignInFormIsRefusedWithAStandaloneCard() {
        given()
                .header("Sec-Fetch-Site", "cross-site")
                .formParam("j_username", "origin-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(403)
                .header("Content-Type", containsString("text/html"))
                .body(containsString("sent from another site"))
                .body(containsString("/ui/login"));
    }

    @Test
    void foreignOriginIsRefusedEvenWhenTheFetchMetadataIsMissing() {
        given()
                .header("Origin", "https://evil.example")
                .formParam("j_username", "origin-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(403);
    }

    @Test
    void sameOriginSignInFormIsAccepted() {
        String origin = origin();
        given()
                .header("Origin", origin)
                .header("Sec-Fetch-Site", "same-origin")
                .formParam("j_username", "origin-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .header("Location", containsString("/ui/login"));
    }

    @Test
    void sameHostOverHttpsIsAcceptedBehindATlsProxyThatDoesNotForwardTheScheme() {
        given()
                .header("Origin", originOverHttps())
                .header("Sec-Fetch-Site", "same-origin")
                .formParam("j_username", "origin-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302);
    }

    @Test
    void requestWithNeitherOriginNorFetchMetadataIsAccepted() {
        given()
                .formParam("j_username", "origin-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302);
    }

    @Test
    void crossSiteRefusalDoesNotTouchReadOnlyPages() {
        given()
                .header("Sec-Fetch-Site", "cross-site")
                .when().get("/ui/login")
                .then().statusCode(200)
                .header("Content-Security-Policy", containsString("frame-ancestors 'none'"));
    }

    private String origin() {
        return originWithScheme(loginPage.getProtocol());
    }

    private String originOverHttps() {
        return originWithScheme("https");
    }

    private String originWithScheme(String scheme) {
        URL base = loginPage;
        return scheme + "://" + base.getHost() + (base.getPort() == -1 ? "" : ":" + base.getPort());
    }
}
