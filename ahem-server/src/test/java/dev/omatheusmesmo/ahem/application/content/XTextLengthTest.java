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

    @Test
    void countsCjkAsTwoAndAnEmojiSequenceAsTwo() {
        assertEquals(280, XTextLength.length("\u6f22".repeat(140)));
        assertEquals(2, XTextLength.length("\uD83D\uDE00"));
        assertEquals(2, XTextLength.length("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"));
        assertEquals(2, XTextLength.length("\uD83C\uDDE7\uD83C\uDDF7"));
        assertEquals(2, XTextLength.length("\u2764\uFE0F"));
        assertEquals(3, XTextLength.length("123"));
        assertEquals(4, XTextLength.length("cafe\u0301"));
    }

    @Test
    void aUrlEndsBeforeTrailingPunctuationAndCjkText() {
        assertEquals(24, XTextLength.length("https://example.com/a."));
        assertEquals(27, XTextLength.length("https://example.com\u6f22\u5b57"));
    }
}
