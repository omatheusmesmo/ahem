package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.START;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UiPasskeyStepUpProfile.class)
class UiPasskeyStepUpTest {

    @Test
    void addingAndRemovingAskForTheSecondFactorOnceItIsStale() {
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Kept");
        String id = PasskeyWebSupport.listedIds(session).getFirst();
        Ceremony ceremony = PasskeyWebSupport.start(session, csrf);
        Map<String, String> answer = PasskeyWebSupport.answer(ceremony, csrf, "Too late");

        WebStepUpSupport.waitPastStepUpWindow();

        asksForStepUp(PasskeyWebSupport.post(session, START, Map.of("csrf-token", csrf)));
        asksForStepUp(PasskeyWebSupport.finish(session, ceremony, answer));
        asksForStepUp(PasskeyWebSupport.post(session, "/ui/security/passkeys/" + id + "/remove",
                Map.of("csrf-token", csrf)));
        assertEquals(List.of(id), PasskeyWebSupport.listedIds(session));
    }

    private static void asksForStepUp(Response response) {
        String location = response.then().statusCode(303).extract().header("Location");
        assertTrue(location.contains("/ui/security/step-up?returnTo="), location);
    }
}
