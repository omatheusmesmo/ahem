package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/** The browser side of the ceremonies over the web pages: what the scripts of the ceremony pages do. */
final class PasskeyWebSupport {

    static final String PAGE = "/ui/security";
    static final String START = "/ui/security/passkeys/register";
    static final String FINISH = "/ui/security/passkeys";
    static final String CHALLENGE_COOKIE = "_quarkus_webauthn_challenge";

    private static final ObjectConverter CONVERTER = new ObjectConverter();
    private static final Pattern OPTIONS = Pattern.compile("data-options=\"([^\"]*)\"");
    private static final Pattern REMOVE_FORM = Pattern.compile("/ui/security/passkeys/([0-9a-f-]{36})/remove");

    private PasskeyWebSupport() {
    }

    record Ceremony(String options, String challengeCookie) {
    }

    static Response post(String session, String path, Map<String, String> fields) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .contentType("application/x-www-form-urlencoded")
                .formParams(fields)
                .when().post(path);
    }

    static String page(String session) {
        return given().cookie(SESSION_COOKIE, session)
                .when().get(PAGE)
                .then().statusCode(200)
                .extract().asString();
    }

    static Ceremony start(String session, String csrf) {
        return ceremony(post(session, START, Map.of("csrf-token", csrf))
                .then().statusCode(200)
                .extract());
    }

    /** The options and the challenge cookie of a ceremony page. */
    static Ceremony ceremony(ExtractableResponse<Response> response) {
        Matcher options = OPTIONS.matcher(response.asString());
        assertTrue(options.find(), response.asString());
        return new Ceremony(unescape(options.group(1)), response.cookie(CHALLENGE_COOKIE));
    }

    /** A browser with an authenticator of its own. */
    static ClientPlatform device() {
        return new ClientPlatform(Origin.create(UiPasskeyProfile.ORIGIN),
                new WebAuthnAuthenticatorAdaptor(new NoneAttestationAuthenticator()));
    }

    static Map<String, String> answer(Ceremony ceremony, String csrf, String label) {
        return answer(ceremony, csrf, label, device());
    }

    static Map<String, String> answer(Ceremony ceremony, String csrf, String label, ClientPlatform browser) {
        PublicKeyCredential<AuthenticatorAttestationResponse, RegistrationExtensionClientOutput> credential = browser
                .create(CONVERTER.getJsonConverter().readValue(ceremony.options(),
                        PublicKeyCredentialCreationOptions.class));
        Map<String, String> fields = new HashMap<>();
        fields.put("csrf-token", csrf);
        fields.put("label", label);
        fields.put("id", encode(credential.getRawId()));
        fields.put("rawId", encode(credential.getRawId()));
        fields.put("type", credential.getType());
        fields.put("clientDataJSON", encode(credential.getResponse().getClientDataJSON()));
        fields.put("attestationObject", encode(credential.getResponse().getAttestationObject()));
        fields.put("transports", "internal,hybrid,made-up");
        return fields;
    }

    static Response finish(String session, Ceremony ceremony, Map<String, String> fields) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .cookie(CHALLENGE_COOKIE, ceremony.challengeCookie())
                .contentType("application/x-www-form-urlencoded")
                .formParams(fields)
                .when().post(FINISH);
    }

    /** The form fields the script of an assertion page fills. */
    static Map<String, String> assertion(String options, ClientPlatform browser) {
        PublicKeyCredential<AuthenticatorAssertionResponse, AuthenticationExtensionClientOutput> credential = browser
                .get(CONVERTER.getJsonConverter().readValue(options, PublicKeyCredentialRequestOptions.class));
        AuthenticatorAssertionResponse response = credential.getResponse();
        Map<String, String> fields = new HashMap<>();
        fields.put("passkey", "answer");
        fields.put("id", encode(credential.getRawId()));
        fields.put("rawId", encode(credential.getRawId()));
        fields.put("type", credential.getType());
        fields.put("clientDataJSON", encode(response.getClientDataJSON()));
        fields.put("authenticatorData", encode(response.getAuthenticatorData()));
        fields.put("signature", encode(response.getSignature()));
        fields.put("userHandle", response.getUserHandle() == null ? "" : encode(response.getUserHandle()));
        return fields;
    }

    /** Registers a passkey and returns the session cookie the answer hands out. */
    static String register(String session, String csrf, String label) {
        return register(session, csrf, label, device());
    }

    static String register(String session, String csrf, String label, ClientPlatform browser) {
        Ceremony ceremony = start(session, csrf);
        ExtractableResponse<Response> added = finish(session, ceremony, answer(ceremony, csrf, label, browser))
                .then().statusCode(303)
                .extract();
        assertTrue(added.header("Location").endsWith("flash=passkey-added"), added.header("Location"));
        return added.cookie(SESSION_COOKIE);
    }

    static List<String> listedIds(String session) {
        return REMOVE_FORM.matcher(page(session)).results().map(found -> found.group(1)).toList();
    }

    static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String unescape(String attribute) {
        return attribute.replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }
}
