package dev.omatheusmesmo.ahem.support;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Invites a second user and accepts the invitation over HTTP, the way a real person would, so that the same
 * helper serves unit and integration tests. User names and e-mail addresses are random: tests share a database.
 */
public final class TestUsers {

    public static final String SESSION_COOKIE = "ahem-session";
    public static final String PENDING_COOKIE = "ahem-invitation";
    private static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern RECOVERY_PATTERN = Pattern
            .compile("<li><code>([A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4})</code></li>");
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final String REDIRECT = "http://127.0.0.1:8765/callback";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";

    private TestUsers() {
    }

    public static TestUser create(String ceiling) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String email = "user-" + suffix + "@example.org";
        Invitation invitation = invite(email, ceiling);
        return accept(invitation.token(), "user-" + suffix, email);
    }

    public record Invitation(UUID id, String token, String link) {
    }

    public static Invitation invite(String email, String ceiling) {
        ExtractableResponse<Response> created = ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("email", email, "role", ceiling))
                .when().post("/api/v1/admin/invitations")
                .then().statusCode(201)
                .extract();
        String link = created.path("link");
        return new Invitation(UUID.fromString(created.path("id")), tokenOf(link), link);
    }

    public static String tokenOf(String link) {
        String query = URI.create(link).getRawQuery();
        return URLDecoder.decode(query.substring("token=".length()), StandardCharsets.UTF_8);
    }

    /** Posts the form of the acceptance page and returns the enrolment page with its cookie. */
    public static ExtractableResponse<Response> chooseAccount(String token, String username, String password) {
        return given().redirects().follow(false)
                .formParam("token", token)
                .formParam("username", username)
                .formParam("password", password)
                .formParam("passwordConfirm", password)
                .when().post("/ui/invitation")
                .then()
                .extract();
    }

    public static TestUser accept(String token, String username, String email) {
        String password = "a-long-test-only-passphrase-" + UUID.randomUUID();
        ExtractableResponse<Response> enrolment = chooseAccount(token, username, password);
        assertEquals(200, enrolment.statusCode());
        byte[] secret = TotpCodec.decodeBase32(single(SECRET_PATTERN, enrolment.asString()));
        long step = TotpSteps.previousStep();
        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(PENDING_COOKIE, enrolment.cookie(PENDING_COOKIE))
                .formParam("token", token)
                .formParam("code", TotpCodec.generateCodeForStep(secret, step, TotpCodec.DIGITS))
                .when().post("/ui/invitation/confirm")
                .then()
                .extract();
        assertEquals(200, confirmed.statusCode(), "confirming the invitation; a redirect means that the pending"
                + " account cookie was not accepted");
        String done = confirmed.asString();
        Queue<String> codes = new ConcurrentLinkedQueue<>(all(RECOVERY_PATTERN, done));
        assertEquals(10, codes.size(), () -> SECRET_PATTERN.matcher(done).find()
                ? "the enrolment page came back: the TOTP code was rejected"
                : "the page has neither the recovery codes nor the enrolment form");
        UUID id = null;
        for (int page = 0; id == null; page++) {
            List<Map<String, Object>> users = ApiKeys.asAdmin()
                    .queryParam("page", page).queryParam("size", 100)
                    .when().get("/api/v1/admin/users")
                    .then().statusCode(200)
                    .extract().jsonPath().getList("$");
            assertNotNull(users.isEmpty() ? null : users, "the new user is listed");
            id = users.stream().filter(user -> username.equals(user.get("username")))
                    .map(user -> UUID.fromString((String) user.get("id")))
                    .findFirst().orElse(null);
        }
        return new TestUser(id, username, email, password, secret, codes, new AtomicLong(step));
    }

    public record TestUser(UUID id, String username, String email, String password, byte[] secret,
            Queue<String> recoveryCodes, AtomicLong lastStep) {

        public ExtractableResponse<Response> postPassword(String attempt) {
            return given().redirects().follow(false)
                    .formParam("j_username", username)
                    .formParam("j_password", attempt)
                    .when().post("/ui/j_security_check")
                    .then()
                    .extract();
        }

        /** Signs in with the password and a recovery code, and returns the session cookie. */
        public String signIn() {
            String challenge = postPassword(password).cookie(CHALLENGE_COOKIE);
            return given().redirects().follow(false)
                    .cookie(CHALLENGE_COOKIE, challenge)
                    .formParam("code", recoveryCodes.remove())
                    .when().post("/ui/login/totp")
                    .then().statusCode(302)
                    .extract().cookie(SESSION_COOKIE);
        }

        /**
         * A TOTP code the server has not accepted yet. The server accepts one step either side of now and no step
         * twice, so this waits for the clock when the next free step is still too far ahead.
         */
        public String freshCode() {
            long step = Math.max(TotpSteps.previousStep(), lastStep.get() + 1);
            while (step > TotpCodec.timeStep(Instant.now()) + 1) {
                pause();
            }
            lastStep.set(step);
            return TotpCodec.generateCodeForStep(secret, step, TotpCodec.DIGITS);
        }

        /** Runs the whole OAuth authorization code flow with PKCE as this user, granting {@code role}. */
        public Tokens authorize(String role) {
            Code code = authorizationCode(role);
            ExtractableResponse<Response> tokens = exchange(code)
                    .then().statusCode(200)
                    .extract();
            return new Tokens(code.clientId(), tokens.path("access_token"), tokens.path("refresh_token"));
        }

        /** Signs in and approves the consent page, stopping before the code is exchanged. */
        public Code authorizationCode(String role) {
            String session = signIn();
            String clientId = registerClient();
            String consent = consentPage(session, clientId, role).asString();
            String location = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .formParam("csrf-token", single(CSRF_PATTERN, consent))
                    .formParam("decision", "approve")
                    .formParam("client_id", clientId)
                    .formParam("redirect_uri", REDIRECT)
                    .formParam("code_challenge", challenge())
                    .formParam("code_challenge_method", "S256")
                    .formParam("role", role)
                    .when().post("/oauth/authorize")
                    .then().statusCode(302)
                    .extract().header("Location");
            String code = location.substring(location.indexOf("code=") + 5).split("&")[0];
            return new Code(clientId, URLDecoder.decode(code, StandardCharsets.UTF_8));
        }

        /** Creates an API key with these roles, using a token of this user and a TOTP code. */
        public Key createKey(Tokens tokens, String role) {
            ExtractableResponse<Response> created = withBearer(tokens.accessToken())
                    .header("X-Ahem-Totp", freshCode())
                    .contentType("application/json")
                    .body(Map.of("name", "test-" + UUID.randomUUID(), "roles", List.of(role)))
                    .when().post("/api/v1/api-keys")
                    .then().statusCode(201)
                    .extract();
            return new Key(UUID.fromString(created.path("id")), created.path("key"));
        }
    }

    public record Tokens(String clientId, String accessToken, String refreshToken) {
    }

    public record Key(UUID id, String secret) {
    }

    public record Code(String clientId, String value) {
    }

    public static Response exchange(Code code) {
        return given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", code.value())
                .formParam("redirect_uri", REDIRECT)
                .formParam("client_id", code.clientId())
                .formParam("code_verifier", VERIFIER)
                .when().post("/oauth/token");
    }

    public static RequestSpecification withBearer(String token) {
        return given().header("Authorization", "Bearer " + token);
    }

    public static String registerClient() {
        return given()
                .contentType("application/json")
                .body("{\"client_name\":\"multi-user-" + UUID.randomUUID() + "\",\"redirect_uris\":[\"" + REDIRECT
                        + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then().statusCode(201)
                .extract().path("client_id");
    }

    public static ExtractableResponse<Response> consentPage(String session, String clientId, String scope) {
        return given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", REDIRECT)
                .queryParam("code_challenge", challenge())
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", scope)
                .when().get("/oauth/authorize")
                .then().statusCode(200)
                .extract();
    }

    public static String csrfOf(String session, String path) {
        String html = given().cookie(SESSION_COOKIE, session)
                .when().get(path)
                .then().statusCode(200)
                .extract().asString();
        return single(CSRF_PATTERN, html);
    }

    private static String challenge() {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(VERIFIER.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static String single(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        if (!matcher.find()) {
            throw new AssertionError("No match for " + pattern);
        }
        return matcher.group(1);
    }

    private static List<String> all(Pattern pattern, String html) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(html);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
