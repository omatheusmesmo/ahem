package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.AuthenticatorAssertionResponse;
import com.webauthn4j.data.AuthenticatorAttestationResponse;
import com.webauthn4j.data.PublicKeyCredential;
import com.webauthn4j.data.PublicKeyCredentialCreationOptions;
import com.webauthn4j.data.PublicKeyCredentialRequestOptions;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.extension.client.AuthenticationExtensionClientOutput;
import com.webauthn4j.data.extension.client.RegistrationExtensionClientOutput;
import com.webauthn4j.test.authenticator.webauthn.NoneAttestationAuthenticator;
import com.webauthn4j.test.authenticator.webauthn.WebAuthnAuthenticatorAdaptor;
import com.webauthn4j.test.client.ClientPlatform;

import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(PasskeyProbeProfile.class)
class PasskeyProbeTest {

    private static final String BASE = "/api/v1/test/passkeys";
    private static final String CHALLENGE_COOKIE = "_quarkus_webauthn_challenge";
    private static final String LOGIN_COOKIE = "quarkus-credential";
    private static final ObjectConverter CONVERTER = new ObjectConverter();

    private final NoneAttestationAuthenticator authenticator = new NoneAttestationAuthenticator();
    private final ClientPlatform browser = new ClientPlatform(Origin.create(PasskeyProbeProfile.ORIGIN),
            new WebAuthnAuthenticatorAdaptor(authenticator));

    @Test
    void registersAndAsserts() {
        String credentialId = register();

        ExtractableResponse<Response> first = assertOnce();
        ExtractableResponse<Response> second = assertOnce();

        assertEquals(credentialId, first.path("credentialId"));
        assertTrue(second.<Number> path("counter").longValue() > first.<Number> path("counter").longValue());
    }

    @Test
    void keepsTheNameTheHostAndTheKnownTransports() {
        Ceremony ceremony = options("registration");

        answer("registration", ceremony.cookie(), attestation(ceremony)).then().statusCode(200)
                .body("label", equalTo("Test key"))
                .body("relyingPartyId", equalTo("localhost"))
                .body("transports", contains("hybrid", "internal"));
    }

    @Test
    void refusesARegistrationFromAnotherOrigin() {
        Ceremony ceremony = options("registration");
        browser.setOrigin(Origin.create("http://localhost:9999"));

        answer("registration", ceremony.cookie(), attestation(ceremony)).then().statusCode(422);
    }

    @Test
    void doesNotTakeTheOriginFromTheRequest() {
        Ceremony ceremony = options("registration");
        browser.setOrigin(Origin.create("http://localhost:" + RestAssured.port));

        answer("registration", ceremony.cookie(), attestation(ceremony)).then().statusCode(422);
    }

    @Test
    void refusesAnAssertionFromAnotherOrigin() {
        register();
        Ceremony ceremony = options("assertion");
        browser.setOrigin(Origin.create("http://localhost:9999"));

        answer("assertion", ceremony.cookie(), assertion(ceremony)).then().statusCode(422);
    }

    @Test
    void refusesAnAnswerToAChallengeThatIsNotTheOneOfTheCookie() {
        register();
        Ceremony first = options("assertion");
        Ceremony second = options("assertion");

        answer("assertion", first.cookie(), assertion(second)).then().statusCode(422);
    }

    @Test
    void refusesAnAnswerToAChallengeThatWasNeverIssued() {
        register();
        Ceremony ceremony = options("assertion");
        PublicKeyCredentialRequestOptions forged = CONVERTER.getJsonConverter().readValue(
                ceremony.json().replaceAll("\"challenge\":\"[^\"]+\"",
                        "\"challenge\":\"" + encode(new byte[64]) + "\""),
                PublicKeyCredentialRequestOptions.class);

        answer("assertion", ceremony.cookie(), assertionBody(browser.get(forged))).then().statusCode(422);
    }

    @Test
    void refusesTheSameAssertionTwice() {
        register();
        Ceremony ceremony = options("assertion");
        Map<String, Object> answer = assertion(ceremony);
        answer("assertion", ceremony.cookie(), answer).then().statusCode(200);

        answer("assertion", ceremony.cookie(), answer).then().statusCode(422);
    }

    @Test
    void refusesACounterThatDidNotAdvance() {
        register();
        assertOnce();
        authenticator.setCountUpEnabled(false);
        Ceremony stale = options("assertion");

        answer("assertion", stale.cookie(), assertion(stale)).then().statusCode(422);

        authenticator.setCountUpEnabled(true);
        assertOnce();
    }

    @Test
    void startsOverWhenTheClientKeepsAUsedChallengeCookie() {
        register();
        Ceremony ceremony = options("assertion");
        answer("assertion", ceremony.cookie(), assertion(ceremony)).then().statusCode(200);

        ExtractableResponse<Response> again = ApiKeys.asAdmin()
                .contentType("application/json")
                .cookie(CHALLENGE_COOKIE, ceremony.cookie())
                .when().post(BASE + "/assertion/options")
                .then().statusCode(422)
                .extract();

        assertEquals("", again.detailedCookie(CHALLENGE_COOKIE).getValue());
        assertEquals(0, again.detailedCookie(CHALLENGE_COOKIE).getMaxAge());
    }

    @Test
    void refusesAnAnswerWithoutTheChallengeCookie() {
        register();
        Ceremony ceremony = options("assertion");

        ApiKeys.asAdmin().contentType("application/json").body(assertion(ceremony))
                .when().post(BASE + "/assertion")
                .then().statusCode(422);
    }

    @Test
    void isForInstanceAdministratorsOnly() {
        ApiKeys.withKey(ApiKeys.secretWith(Roles.EDITOR)).contentType("application/json")
                .when().post(BASE + "/registration/options")
                .then().statusCode(403);
    }

    @ParameterizedTest
    @CsvSource({
            "/api/v1/info, 401",
            "/q/openapi, 401",
            "/q/webauthn/register-options-challenge, 401",
            "/anything-else, 401",
            "/ui/dashboard, 302",
            "/ui/security, 302",
            "/oauth/authorize, 302"
    })
    void noCookieOfTheExtensionOpensAProtectedSurface(String path, int refusal) {
        String cookie = options("registration").cookie();

        given().redirects().follow(false)
                .cookie(LOGIN_COOKIE, cookie)
                .cookie(CHALLENGE_COOKIE, cookie)
                .when().get(path)
                .then().statusCode(refusal);
    }

    private String register() {
        Ceremony ceremony = options("registration");
        return answer("registration", ceremony.cookie(), attestation(ceremony))
                .then().statusCode(200)
                .extract().path("credentialId");
    }

    private ExtractableResponse<Response> assertOnce() {
        Ceremony ceremony = options("assertion");
        return answer("assertion", ceremony.cookie(), assertion(ceremony))
                .then().statusCode(200)
                .extract();
    }

    private static Ceremony options(String kind) {
        ExtractableResponse<Response> response = ApiKeys.asAdmin()
                .contentType("application/json")
                .when().post(BASE + "/" + kind + "/options")
                .then().statusCode(200)
                .extract();
        String cookie = response.cookie(CHALLENGE_COOKIE);
        assertNotNull(cookie);
        return new Ceremony(response.asString(), cookie);
    }

    private static Response answer(String kind, String cookie, Map<String, Object> body) {
        return ApiKeys.asAdmin()
                .contentType("application/json")
                .cookie(CHALLENGE_COOKIE, cookie)
                .body(body)
                .when().post(BASE + "/" + kind);
    }

    private Map<String, Object> attestation(Ceremony ceremony) {
        PublicKeyCredential<AuthenticatorAttestationResponse, RegistrationExtensionClientOutput> credential = browser
                .create(CONVERTER.getJsonConverter().readValue(ceremony.json(),
                        PublicKeyCredentialCreationOptions.class));
        Map<String, Object> body = envelope(credential.getRawId(), credential.getType(),
                credential.getResponse().getClientDataJSON());
        body.put("attestationObject", encode(credential.getResponse().getAttestationObject()));
        body.put("transports", List.of("internal", "hybrid", "made-up"));
        body.put("label", "Test key");
        return body;
    }

    private Map<String, Object> assertion(Ceremony ceremony) {
        return assertionBody(browser.get(CONVERTER.getJsonConverter().readValue(ceremony.json(),
                PublicKeyCredentialRequestOptions.class)));
    }

    private static Map<String, Object> assertionBody(
            PublicKeyCredential<AuthenticatorAssertionResponse, AuthenticationExtensionClientOutput> credential) {
        AuthenticatorAssertionResponse response = credential.getResponse();
        Map<String, Object> body = envelope(credential.getRawId(), credential.getType(), response.getClientDataJSON());
        body.put("authenticatorData", encode(response.getAuthenticatorData()));
        body.put("signature", encode(response.getSignature()));
        body.put("userHandle", response.getUserHandle() == null ? null : encode(response.getUserHandle()));
        return body;
    }

    private static Map<String, Object> envelope(byte[] rawId, String type, byte[] clientData) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", encode(rawId));
        body.put("rawId", encode(rawId));
        body.put("type", type);
        body.put("clientDataJSON", encode(clientData));
        return body;
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private record Ceremony(String json, String cookie) {
    }
}
