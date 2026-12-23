package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PostLinkTest {

    @ParameterizedTest
    @CsvSource({
            "X, https://x.com/ahem/status/1001",
            "LINKEDIN, https://www.linkedin.com/feed/update/urn:li:share:6844785523593134080",
            "LINKEDIN, https://www.linkedin.com/feed/update/urn:li:ugcPost:7541325195001696256",
            "INSTAGRAM, https://www.instagram.com/p/abc123/",
            "INSTAGRAM, https://www.instagram.com/reel/abc123/",
            "YOUTUBE, https://www.youtube.com/watch?v=long-vid-1",
            "YOUTUBE, https://www.youtube.com/shorts/short-vid-1",
    })
    void keepsTheLinksThePublishersStore(Network network, String url) {
        assertEquals(url, PostLink.safe(network, url));
        assertEquals(url, PostLink.safeOnAnyNetwork(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://x.com/ahem/status/1",
            "javascript:alert(1)",
            "data:text/html,hello",
            "//x.com/ahem/status/1",
            "/ui/security",
            "https://evil.example/ahem/status/1",
            "https://x.com.evil.example/ahem/status/1",
            "https://x.com@evil.example/ahem/status/1",
            "https://evil.example@x.com/ahem/status/1",
            "https://x.com:8443/ahem/status/1",
            "https://evil.example\\@x.com/ahem",
            "https://x.com/ahem status",
            "   ",
    })
    void refusesAnythingElse(String url) {
        assertNull(PostLink.safe(Network.X, url));
        assertNull(PostLink.safeOnAnyNetwork(url));
    }

    @ParameterizedTest
    @CsvSource({
            "LINKEDIN, https://x.com/ahem/status/1",
            "X, https://www.youtube.com/watch?v=a",
    })
    void refusesTheHostOfAnotherNetwork(Network network, String url) {
        assertNull(PostLink.safe(network, url));
    }
}
