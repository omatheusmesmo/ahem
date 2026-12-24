package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.UiSecurityResourceSessionTest.assertSignInRedirect;
import static org.mockito.Mockito.mock;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;

class UiPasskeyResourceSessionTest {

    private final UiPasskeyResource resource = new UiPasskeyResource(null, null, null, mock(StepUpGuard.class),
            mock(UiCsrf.class), null, null, null, null, null);

    @Test
    void startingARegistrationWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.start("token"));
    }

    @Test
    void finishingARegistrationWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.finish("label", "id", "rawId", "public-key", "data", "object", null, "token"));
    }

    @Test
    void removingAPasskeyWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.remove(UUID.randomUUID(), "token"));
    }

    @Test
    void turningPasskeyOnlyOnWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.enablePasskeyOnly("token"));
    }

    @Test
    void turningPasskeyOnlyOffWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.disablePasskeyOnly("token"));
    }
}
