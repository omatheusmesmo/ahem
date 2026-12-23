package dev.omatheusmesmo.ahem.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import java.net.URI;
import java.util.UUID;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;

class UiSecurityResourceSessionTest {

    private final UiSecurityResource resource = new UiSecurityResource(null, null, null, null, null, null, null, null,
            mock(StepUpGuard.class), mock(UiCsrf.class), null, null, null, null, null, null, null, null, null);

    @Test
    void signingOutOneSessionWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.signOutSession(UUID.randomUUID(), "token"));
    }

    @Test
    void replacingTheAuthenticatorWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.startReplacement("token"));
    }

    @Test
    void signingOutEverywhereWithoutAWebSessionGoesToTheSignInPage() {
        assertSignInRedirect(resource.signOutEverywhere("token"));
    }

    private static void assertSignInRedirect(Response response) {
        assertEquals(303, response.getStatus());
        assertEquals(URI.create("/ui/login"), response.getLocation());
    }
}
