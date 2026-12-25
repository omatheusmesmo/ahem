package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class UserCodeTest {

    @Test
    void whatAPersonTypesIsComparedWithoutCaseOrSeparators() {
        for (String typed : new String[] { "BCDF-GHJK", "bcdfghjk", " bcdf ghjk ", "Bcdf\u2013Ghjk", "b.c_d-f ghjk" }) {
            assertEquals(Optional.of("BCDFGHJK"), UserCode.normalize(typed), typed);
        }
    }

    @Test
    void whatCannotBeACodeIsRefused() {
        for (String typed : new String[] { null, "", "BCDFGHJ", "BCDFGHJKL", "ABCDFGHJ", "BCDFGHJ1",
                "B".repeat(70) }) {
            assertEquals(Optional.empty(), UserCode.normalize(typed), String.valueOf(typed));
        }
    }

    @Test
    void aGeneratedCodeIsReadBackFromItsShownForm() {
        String code = UserCode.generate(new SecureRandom());

        assertTrue(UserCode.format(code).matches("[A-Z]{4}-[A-Z]{4}"));
        assertEquals(Optional.of(code), UserCode.normalize(UserCode.format(code)));
    }
}
