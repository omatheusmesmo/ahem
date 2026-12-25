package dev.omatheusmesmo.ahem.application.content.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.omatheusmesmo.ahem.application.content.XTextLength;

class XThreadSplitterTest {

    static Stream<String> texts() {
        return Stream.of(
                ("A paragraph of the post, long enough to matter. ".repeat(4) + "\n\n").repeat(5),
                "One sentence here! Another one there? And a third... ".repeat(20),
                "Read https://example.com/a/very/long/path?x=1. Then https://example.org/b. ".repeat(15),
                "An emoji \uD83D\uDE00 and a family \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67. ".repeat(20),
                "\u6F22\u5B57\u306E\u6587\u3067\u3059\u3002".repeat(40),
                "First line\nsecond line.\r\n \r\nNew paragraph. ".repeat(20));
    }

    @ParameterizedTest
    @MethodSource("texts")
    void everyPostFitsAndNoTextIsLost(String body) {
        List<String> posts = XThreadSplitter.split(body, XTextLength.MAX_LENGTH);

        assertTrue(posts.size() > 1);
        posts.forEach(post -> assertTrue(XTextLength.length(post) <= XTextLength.MAX_LENGTH, post));
        int from = 0;
        for (String post : posts) {
            int at = body.indexOf(post, from);
            assertTrue(at >= from, post);
            assertTrue(body.substring(from, at).isBlank(), body.substring(from, at));
            from = at + post.length();
        }
        assertTrue(body.substring(from).isBlank());
    }

    @ParameterizedTest
    @MethodSource("shortTexts")
    void aTextThatFitsStaysOnePost(String body) {
        assertEquals(List.of(body.strip()), XThreadSplitter.split(body, XTextLength.MAX_LENGTH));
    }

    static Stream<String> shortTexts() {
        return Stream.of("", "Short.\n\nTwo paragraphs.", "a".repeat(280), "\u6F22".repeat(140));
    }

    @ParameterizedTest
    @MethodSource("tooLong")
    void aSentenceThatCannotBeSplitStaysWhole(String sentence) {
        assertEquals(List.of("Intro.", sentence), XThreadSplitter.split("Intro.\n\n" + sentence, XTextLength.MAX_LENGTH));
    }

    @ParameterizedTest
    @MethodSource("texts")
    void anAccountWithLongPostsKeepsTheSameTextInOnePost(String body) {
        assertEquals(List.of(body.strip()), XThreadSplitter.split(body, XTextLength.LONG_POST_MAX_LENGTH));
    }

    @ParameterizedTest
    @MethodSource("overTheLongLimit")
    void aTextOverTheLongLimitIsStillSplit(String body) {
        List<String> posts = XThreadSplitter.split(body, XTextLength.LONG_POST_MAX_LENGTH);

        assertEquals(2, posts.size());
        posts.forEach(post -> assertTrue(XTextLength.length(post) <= XTextLength.LONG_POST_MAX_LENGTH));
    }

    static Stream<String> overTheLongLimit() {
        return Stream.of("a".repeat(24_000) + ".\n\n" + "b".repeat(2_000) + ".");
    }

    static Stream<String> tooLong() {
        return Stream.of("word ".repeat(70).strip() + ".", "\u6F22".repeat(141));
    }
}
