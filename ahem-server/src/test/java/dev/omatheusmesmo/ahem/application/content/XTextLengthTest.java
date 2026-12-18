package dev.omatheusmesmo.ahem.application.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class XTextLengthTest {

    @Test
    void countsPlainTextAndUrlsAtTwentyThreeCharacters() {
        assertEquals(0, XTextLength.length(""));
        assertEquals(280, XTextLength.length("a".repeat(280)));
        assertEquals(281, XTextLength.length("a".repeat(281)));

        String longUrl = "https://example.com/some/very/long/article/path/with/many/segments?utm_source=ahem";
        String textWithLongUrl = "a".repeat(257) + longUrl;
        assertEquals(280, XTextLength.length(textWithLongUrl));

        String shortUrl = "http://x.co";
        assertEquals(23 + 1 + 5, XTextLength.length(shortUrl + " hello"));
    }
}
