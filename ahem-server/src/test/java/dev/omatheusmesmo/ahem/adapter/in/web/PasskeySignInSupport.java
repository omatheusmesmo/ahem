package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;

import java.util.Map;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.restassured.response.Response;

/** The second factor step of a sign-in, after the password. */
final class PasskeySignInSupport {

    static final String SECOND_FACTOR = "/ui/login/totp";
    static final String PENDING = "ahem-totp-challenge";
    static final String REFUSED = SECOND_FACTOR + "?error=passkey";

    private PasskeySignInSupport() {
    }

    static String passwordStep(TestUser user) {
        return user.postPassword(user.password()).cookie(PENDING);
    }

    static Response page(String pending) {
        return given().redirects().follow(false)
                .cookie(PENDING, pending)
                .when().get(SECOND_FACTOR);
    }

    static Response start(String pending) {
        return given().redirects().follow(false)
                .cookie(PENDING, pending)
                .formParam("passkey", "start")
                .when().post(SECOND_FACTOR);
    }

    static Ceremony ceremony(String pending) {
        return PasskeyWebSupport.ceremony(start(pending).then().statusCode(200).extract());
    }

    static Response answer(String pending, String challengeCookie, Map<String, String> fields) {
        return given().redirects().follow(false)
                .cookie(PENDING, pending)
                .cookie(PasskeyWebSupport.CHALLENGE_COOKIE, challengeCookie)
                .contentType("application/x-www-form-urlencoded")
                .formParams(fields)
                .when().post(SECOND_FACTOR);
    }
}
