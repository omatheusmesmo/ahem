package dev.omatheusmesmo.ahem.application.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ChatTextTest {

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "@everyone; `@everyone`",
            "<@123>; `\u2039@123\u203a`",
            "<!channel>; `\u2039!channel\u203a`",
            "[click](https://evil.example); `[click](https://evil.example)`",
            "a`b``@here; `ab@here`" })
    void markupIsKeptInsideOneCodeSpan(String typed, String shown) {
        assertEquals(shown, ChatText.code(typed));
    }

    @Test
    void lineBreaksBecomeSpacesAndInvisibleCharactersGo() {
        assertEquals("`one  two three`", ChatText.code("one\r\ntwo\u2028\u202ethree"));
    }

    @Test
    void aLongValueIsCut() {
        String kept = "x".repeat(ChatText.MAX_LENGTH);

        assertEquals("`" + kept + "`", ChatText.code(kept));
        assertEquals("`" + kept + "...`", ChatText.code(kept + "tail"));
    }

    @Test
    void aCharacterOfTwoUnitsIsNotCutInHalf() {
        String bell = "\ud83d\udd14";

        assertEquals("`" + bell.repeat(ChatText.MAX_LENGTH) + "...`",
                ChatText.code(bell.repeat(ChatText.MAX_LENGTH + 1)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "   ", "```", "\n\t" })
    void nothingVisibleGivesNoValue(String typed) {
        assertNull(ChatText.code(typed));
        assertNull(ChatField.untrusted("Who", typed));
    }
}
