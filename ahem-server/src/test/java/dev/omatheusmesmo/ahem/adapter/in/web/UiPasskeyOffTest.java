package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.START;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UiPasskeyOffTest {

    @Test
    void offersNoCeremonyWithoutAnOrigin() {
        String session = TestUsers.create("approver").signIn();
        String page = PasskeyWebSupport.page(session);
        assertTrue(page.contains("Passkeys are not set up on this server"), page);
        assertFalse(page.contains("action=\"" + START + "\""), page);

        String location = PasskeyWebSupport
                .post(session, START, Map.of("csrf-token", TestUsers.csrfOf(session, PAGE)))
                .then().statusCode(303)
                .extract().header("Location");

        assertTrue(location.endsWith("flash=passkey-not-started"), location);
    }

    @Test
    void asksForACodeOnlyWithoutAnOrigin() {
        TestUser user = TestUsers.create("reader");
        String pending = PasskeySignInSupport.passwordStep(user);

        assertFalse(PasskeySignInSupport.page(pending).asString().contains("Use a passkey"));
        String location = PasskeySignInSupport.start(pending).then().statusCode(302).extract().header("Location");

        assertTrue(location.endsWith(PasskeySignInSupport.REFUSED), location);
    }
}
