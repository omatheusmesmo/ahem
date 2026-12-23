package dev.omatheusmesmo.ahem.password;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    private static final PasswordPolicy DEFAULTS = PasswordPolicy.defaults();

    @Test
    void nineteenCharactersAreRefusedAndTheMessageCountsThem() {
        String password = "a".repeat(19);

        PasswordRejectedException refused = assertThrows(PasswordRejectedException.class,
                () -> DEFAULTS.check(password.toCharArray(), "admin"));

        assertEquals("The password must have at least 20 characters; it has 19.", refused.getMessage());
    }

    @Test
    void twentyCharactersAreAccepted() {
        assertDoesNotThrow(() -> DEFAULTS.check("a".repeat(20).toCharArray(), "admin"));
    }

    @Test
    void oneHundredAndTwentyEightCharactersAreAcceptedAndOneMoreIsRefused() {
        assertDoesNotThrow(() -> DEFAULTS.check("b".repeat(128).toCharArray(), "admin"));

        PasswordRejectedException refused = assertThrows(PasswordRejectedException.class,
                () -> DEFAULTS.check("b".repeat(129).toCharArray(), "admin"));

        assertEquals("The password must have at most 128 characters; it has 129.", refused.getMessage());
    }

    @Test
    void lengthCountsCodePointsNotUtf16Units() {
        String twentyEmoji = "\uD83D\uDC25".repeat(20);

        assertDoesNotThrow(() -> DEFAULTS.check(twentyEmoji.toCharArray(), "admin"));
        assertThrows(PasswordRejectedException.class,
                () -> DEFAULTS.check("\uD83D\uDC25".repeat(19).toCharArray(), "admin"));
    }

    @Test
    void passwordEqualToTheUserNameIsRefusedWithoutEchoingIt() {
        String userName = "correct-horse-battery-staple-admin";

        PasswordRejectedException refused = assertThrows(PasswordRejectedException.class,
                () -> DEFAULTS.check(userName.toCharArray(), userName));

        assertEquals("The password must not be the same as the user name.", refused.getMessage());
        assertFalse(refused.getMessage().contains(userName));
    }

    @Test
    void userNameRuleIsSkippedWhenNoUserNameIsGiven() {
        assertDoesNotThrow(() -> DEFAULTS.check("a".repeat(20).toCharArray(), null));
    }

    @Test
    void rejectionMessagesNeverContainThePassword() {
        String password = "short-secret";

        PasswordRejectedException refused = assertThrows(PasswordRejectedException.class,
                () -> DEFAULTS.check(password.toCharArray(), "admin"));

        assertFalse(refused.getMessage().contains(password));
    }

    @Test
    void configuredMinimumMayBeHigherButNeverLowerThanTwenty() {
        PasswordPolicy stricter = new PasswordPolicy(24);

        assertThrows(PasswordRejectedException.class, () -> stricter.check("a".repeat(23).toCharArray(), "admin"));
        assertDoesNotThrow(() -> stricter.check("a".repeat(24).toCharArray(), "admin"));
        assertThrows(IllegalArgumentException.class, () -> new PasswordPolicy(19));
        assertThrows(IllegalArgumentException.class, () -> new PasswordPolicy(129));
    }
}
