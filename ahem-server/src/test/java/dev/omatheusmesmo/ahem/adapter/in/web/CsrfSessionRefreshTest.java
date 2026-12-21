package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;

@QuarkusTest
class CsrfSessionRefreshTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    @Inject
    MutableClock clock;

    @Inject
    UiCsrf csrf;

    @Inject
    WebSessionCodec codec;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void formRenderedWhenIdleTimeoutSlidesIsAcceptedWithTheRefreshedCookie() {
        clock.fix(Instant.now());
        String session = login();

        String firstPage = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .extract().asString();
        String firstToken = extractCsrf(firstPage);

        clock.advance(Duration.ofMinutes(16));

        ExtractableResponse<Response> rendered = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .extract();
        String refreshedSession = rendered.cookie(SESSION_COOKIE);
        assertNotNull(refreshedSession);
        assertNotEquals(session, refreshedSession);

        String renderedToken = extractCsrf(rendered.asString());
        assertEquals(firstToken, renderedToken);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, refreshedSession)
                .formParam(UiCsrf.FORM_FIELD, renderedToken)
                .when().post("/ui/logout")
                .then()
                .statusCode(303)
                .header("Location", endsWith("/ui/login"));
    }

    @Test
    void formRenderedBeforeAStepUpIsAcceptedAfterTheCookieIsReissued() {
        Instant now = Instant.now();
        WebSessionInfo session = sessionAt(now);
        String beforeStepUp = codec.encodeSession(session);
        String afterStepUp = codec.encodeSession(session.withTotpVerified(now.plusSeconds(60), true));
        String otherSession = codec.encodeSession(sessionAt(now));

        String token = csrf.token(contextWithSessionCookie(beforeStepUp));

        assertFalse(token.isEmpty());
        assertTrue(csrf.valid(contextWithSessionCookie(afterStepUp), token));
        assertFalse(csrf.valid(contextWithSessionCookie(otherSession), token));
    }

    @Test
    void requestWithoutAValidSessionCookieGetsAnEmptyTokenAndFailsValidation() {
        RoutingContext context = mock(RoutingContext.class);
        HttpServerRequest request = mock(HttpServerRequest.class);
        when(context.request()).thenReturn(request);

        assertEquals("", csrf.token(null));
        assertEquals("", csrf.token(context));
        assertFalse(csrf.valid(context, "forged-token"));

        when(request.getCookie(SESSION_COOKIE)).thenReturn(Cookie.cookie(SESSION_COOKIE, "not-a-session"));
        assertEquals("", csrf.token(context));
        assertFalse(csrf.valid(context, "forged-token"));
    }

    private static WebSessionInfo sessionAt(Instant now) {
        return new WebSessionInfo(UUID.randomUUID(), UUID.randomUUID(), SecurityTestResource.ADMIN_USERNAME, 1, now,
                now, null, true);
    }

    private static RoutingContext contextWithSessionCookie(String value) {
        RoutingContext context = mock(RoutingContext.class);
        HttpServerRequest request = mock(HttpServerRequest.class);
        when(context.request()).thenReturn(request);
        when(request.getCookie(SESSION_COOKIE)).thenReturn(Cookie.cookie(SESSION_COOKIE, value));
        return context;
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    private static String extractCsrf(String html) {
        Matcher matcher = CSRF_PATTERN.matcher(html);
        assertTrue(matcher.find(), "Expected csrf-token input in rendered HTML");
        return matcher.group(1);
    }
}
