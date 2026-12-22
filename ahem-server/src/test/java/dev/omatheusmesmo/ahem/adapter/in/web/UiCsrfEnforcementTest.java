package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.ws.rs.HttpMethod;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Finds every state changing browser route in the compiled resources and calls each one with a signed-in session
 * but without a valid token. A route added without a token check answers with something else and fails the build.
 */
@QuarkusTest
class UiCsrfEnforcementTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Set<String> STATE_CHANGING = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final Path CLASSES = Path.of("target", "classes");

    private static final Map<String, String> EXCEPTIONS = Map.of(
            "POST /ui/j_security_check", "password sign-in: there is no session to bind a token to yet",
            "POST /ui/login/totp", "second factor sign-in: there is no session yet, only the signed challenge cookie",
            "POST /ui/invitation", "anonymous invitation form: the single-use invitation token in it is the proof",
            "POST /ui/invitation/confirm",
            "anonymous invitation form: the invitation token and the signed pending-account cookie are the proof");

    @Test
    void everyStateChangingBrowserRouteRefusesARequestWithoutAValidToken() throws Exception {
        Set<String> routes = stateChangingRoutes();
        assertTrue(routes.contains("POST /ui/logout"), "route discovery found " + routes);
        assertTrue(routes.containsAll(EXCEPTIONS.keySet()), "stale exception in " + EXCEPTIONS.keySet());
        String session = login();

        List<String> accepted = new ArrayList<>();
        for (String route : routes) {
            if (EXCEPTIONS.containsKey(route)) {
                continue;
            }
            for (String token : new String[] { null, "forged-token" }) {
                ExtractableResponse<Response> response = call(route, session, token);
                if (!refusedForTheToken(response)) {
                    accepted.add(route + " with token " + token + " answered " + response.statusCode() + " "
                            + response.header("Location"));
                }
            }
        }

        assertEquals(List.of(), accepted);
    }

    private static boolean refusedForTheToken(ExtractableResponse<Response> response) {
        String location = response.header("Location");
        if (location != null) {
            return location.endsWith("/ui/error?message=Invalid%20request");
        }
        return response.asString().contains("Invalid CSRF token");
    }

    private static ExtractableResponse<Response> call(String route, String session, String token) {
        String[] parts = route.split(" ", 2);
        String path = parts[1].replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
        RequestSpecification request = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .contentType("application/x-www-form-urlencoded");
        if (token != null) {
            request.formParam("csrf-token", token);
        }
        return request.when().request(parts[0], path).then().extract();
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    private Set<String> stateChangingRoutes() throws IOException, ClassNotFoundException {
        List<String> classNames;
        try (Stream<Path> files = Files.walk(CLASSES.resolve("dev/omatheusmesmo/ahem/adapter/in"))) {
            classNames = files.map(file -> CLASSES.relativize(file).toString())
                    .filter(name -> name.endsWith(".class"))
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                    .toList();
        }
        Set<String> routes = new TreeSet<>();
        for (String className : classNames) {
            Class<?> resource = Class.forName(className, false, getClass().getClassLoader());
            jakarta.ws.rs.Path base = resource.getAnnotation(jakarta.ws.rs.Path.class);
            if (base == null) {
                continue;
            }
            for (Method method : resource.getDeclaredMethods()) {
                addRoute(routes, base.value(), method);
            }
        }
        return routes;
    }

    private static void addRoute(Set<String> routes, String base, Method method) {
        for (Annotation annotation : method.getAnnotations()) {
            HttpMethod verb = annotation.annotationType().getAnnotation(HttpMethod.class);
            if (verb == null || !STATE_CHANGING.contains(verb.value())) {
                continue;
            }
            jakarta.ws.rs.Path sub = method.getAnnotation(jakarta.ws.rs.Path.class);
            String path = join(base, sub == null ? "" : sub.value());
            if (path.startsWith("/ui/") || path.equals("/oauth/authorize")) {
                routes.add(verb.value() + " " + path);
            }
        }
    }

    private static String join(String base, String sub) {
        return ("/" + base + "/" + sub).replaceAll("/{2,}", "/").replaceAll("/$", "");
    }
}
