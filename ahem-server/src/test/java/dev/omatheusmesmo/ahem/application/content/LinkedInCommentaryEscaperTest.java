package dev.omatheusmesmo.ahem.application.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class LinkedInCommentaryEscaperTest {

    @ParameterizedTest
    @MethodSource("reservedCharacters")
    void escapesReservedCharacter(char reserved, String example) {
        assertEquals("\\" + reserved, LinkedInCommentaryEscaper.escape(String.valueOf(reserved)));
        assertEquals("before\\" + reserved + "after", LinkedInCommentaryEscaper.escape("before" + reserved + "after"));
    }

    private static Stream<Arguments> reservedCharacters() {
        return Stream.of(
                Arguments.of('|', "pipe"),
                Arguments.of('{', "brace"),
                Arguments.of('}', "brace"),
                Arguments.of('@', "at"),
                Arguments.of('[', "bracket"),
                Arguments.of(']', "bracket"),
                Arguments.of('(', "paren"),
                Arguments.of(')', "paren"),
                Arguments.of('<', "angle"),
                Arguments.of('>', "angle"),
                Arguments.of('#', "hash"),
                Arguments.of('\\', "backslash"),
                Arguments.of('*', "star"),
                Arguments.of('_', "underscore"),
                Arguments.of('~', "tilde"));
    }
}
