package dev.omatheusmesmo.ahem.application.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;

class ChatCardsTest {

    private static final Instant AT = Instant.parse("2026-12-21T14:03:11Z");

    @ParameterizedTest
    @ValueSource(strings = { "https://ahem.example.com", "https://ahem.example.com/" })
    void theCardLinksToThePageUnderThePublicAddress(String base) {
        ChatAttachment card = card(base);

        assertEquals("https://ahem.example.com/ui/audit", card.titleLink());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { " ", "http://localhost:8080", "http://localhost:8080/" })
    void thereIsNoLinkWithoutAPublicAddress(String base) {
        assertNull(card(base).titleLink());
    }

    @Test
    void theCardLeavesOutAbsentFieldsAndSaysWhen() {
        ChatAttachment card = card(null);

        assertEquals("#b4233f", card.color());
        assertEquals(AT.getEpochSecond(), card.ts());
        assertEquals(List.of(new ChatField("Who", "`@everyone`", true),
                new ChatField("When", "2026-12-21 14:03 UTC", true)), card.fields());
    }

    @Test
    void aPostLinkIsShownAsItIs() {
        String link = "https://x.com/@me/status/1";

        assertEquals(new ChatField("Post", link, false), ChatField.link("Post", link));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "http://x.com/me/status/1", "https://x.com/me status", "https://x.com/<!channel>",
            "https://x.com/me|label", "https://x.com/`me`", "javascript:alert(1)" })
    void aPostLinkThatIsNotAPlainHttpsAddressIsLeftOut(String link) {
        assertNull(ChatField.link("Post", link));
    }

    private static ChatAttachment card(String base) {
        OAuthConfig config = mock(OAuthConfig.class);
        when(config.publicBaseUrl()).thenReturn(base);
        return new ChatCards(config).card(Severity.DANGER, "Title", "/ui/audit", AT,
                ChatField.untrusted("Who", "@everyone"), ChatField.untrusted("Owner", null), null).getFirst();
    }
}
