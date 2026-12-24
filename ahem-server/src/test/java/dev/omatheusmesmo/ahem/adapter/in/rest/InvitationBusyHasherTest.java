package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.Argon2idPasswordHasher;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.Invitation;
import dev.omatheusmesmo.ahem.support.TotpSteps;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class InvitationBusyHasherTest {

    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");

    @InjectSpy
    Argon2idPasswordHasher hasher;

    @Test
    void aBusyHasherRefusesTheFormAndLeavesTheInvitationUsable() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String email = "busy-" + suffix + "@example.org";
        Invitation invitation = TestUsers.invite(email, "reader");
        doThrow(new PasswordHashBusyException()).when(hasher).hash(any());

        ExtractableResponse<Response> refused = TestUsers.chooseAccount(invitation.token(), "busy-" + suffix,
                "a-long-test-only-passphrase-busy");

        assertEquals(429, refused.statusCode());
        assertNotNull(refused.header("Retry-After"));
        reset(hasher);
        assertNotNull(TestUsers.accept(invitation.token(), "busy-" + suffix, email).id());
    }

    @Test
    void aBusyHasherAtTheConfirmationDoesNotUseUpTheInvitation() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String email = "busy-" + suffix + "@example.org";
        Invitation invitation = TestUsers.invite(email, "reader");
        ExtractableResponse<Response> enrolment = TestUsers.chooseAccount(invitation.token(), "busy-" + suffix,
                "a-long-test-only-passphrase-busy");
        Matcher secret = SECRET_PATTERN.matcher(enrolment.asString());
        assertTrue(secret.find());
        doThrow(new PasswordHashBusyException()).when(hasher).hash(any());

        ExtractableResponse<Response> refused = given().redirects().follow(false)
                .cookie(TestUsers.PENDING_COOKIE, enrolment.cookie(TestUsers.PENDING_COOKIE))
                .formParam("token", invitation.token())
                .formParam("code", TotpCodec.generateCodeForStep(TotpCodec.decodeBase32(secret.group(1)),
                        TotpSteps.previousStep(), TotpCodec.DIGITS))
                .when().post("/ui/invitation/confirm")
                .then()
                .extract();

        assertEquals(429, refused.statusCode());
        reset(hasher);
        assertNotNull(TestUsers.accept(invitation.token(), "busy-" + suffix, email).id());
    }
}
