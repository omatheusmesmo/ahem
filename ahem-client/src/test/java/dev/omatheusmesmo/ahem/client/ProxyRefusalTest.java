package dev.omatheusmesmo.ahem.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.junit.jupiter.api.Test;

class ProxyRefusalTest {

    @Test
    void aRedirectNamesOnlyTheOriginOfTheSignInPage() {
        ProxyRefusal refusal = ProxyRefusal.detect(302, "text/html",
                "https://team.example.com/cdn-cgi/access/login/app?kid=abc&meta=jwt-value", false).orElseThrow();

        assertTrue(refusal.retryable());
        assertTrue(refusal.message().contains("sign-in page at https://team.example.com (HTTP 302)"),
                refusal.message());
        assertFalse(refusal.message().contains("jwt-value"), refusal.message());
    }

    @Test
    void htmlWhereDataWasExpectedIsARefusal() {
        ProxyRefusal refusal = ProxyRefusal.detect(200, "text/html; charset=utf-8", null, false).orElseThrow();

        assertFalse(refusal.retryable());
    }

    @Test
    void a401OrA403ThatIsNotTheServersProblemDocumentComesFromTheProxy() {
        assertTrue(ProxyRefusal.detect(401, null, null, false).orElseThrow().retryable());
        assertFalse(ProxyRefusal.detect(403, "text/html", null, false).orElseThrow().retryable());
        assertTrue(ProxyRefusal.detect(401, "application/json", null, false).isPresent());
    }

    @Test
    void theServersOwnAnswersAreLeftAlone() {
        assertTrue(ProxyRefusal.detect(401, "application/problem+json", null, false).isEmpty());
        assertTrue(ProxyRefusal.detect(403, "application/problem+json;charset=UTF-8", null, false).isEmpty());
        assertTrue(ProxyRefusal.detect(401, "application/json", null, true).isEmpty());
        assertTrue(ProxyRefusal.detect(200, "application/json", null, false).isEmpty());
        assertTrue(ProxyRefusal.detect(204, null, null, false).isEmpty());
        assertTrue(ProxyRefusal.detect(502, "text/html", null, false).isEmpty());
    }

    @Test
    void credentialsStayOnTheConfiguredOrigin() {
        URI server = URI.create("https://ahem.example.com");

        assertTrue(Origins.same(server, URI.create("https://AHEM.example.com:443/oauth/token")));
        assertFalse(Origins.same(server, URI.create("http://ahem.example.com/oauth/token")));
        assertFalse(Origins.same(server, URI.create("https://other.example.com/oauth/token")));
        assertFalse(Origins.same(server, URI.create("https://ahem.example.com:8443/")));
    }
}
