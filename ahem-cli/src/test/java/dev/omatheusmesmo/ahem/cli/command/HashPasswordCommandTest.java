package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.password.Argon2idPhc;

/**
 * Covers {@code --stdin} without the Quarkus launcher: a {@code @QuarkusMainTest} replaces {@code System.in} with a
 * console stream that never reaches its end, so a command that reads standard input waits forever there.
 */
class HashPasswordCommandTest {

    private static final String TWENTY = "abcdefghijklmnopqrst";

    @Test
    void twentyCharactersGiveAVerifiableArgon2idHash() throws Exception {
        String hash = command(20, null).hashNewPassword(input(TWENTY + "\n"));

        assertTrue(hash.startsWith("$argon2id$v=19$m=19456,t=2,p=1$"), hash);
        assertFalse(hash.contains("\n"), hash);
        assertHashOf(TWENTY, hash);
    }

    @Test
    void nineteenCharactersAreRefusedWithoutEchoingThePassword() {
        String nineteen = TWENTY.substring(0, 19);

        CliException refused = assertThrows(CliException.class,
                () -> command(20, null).hashNewPassword(input(nineteen + "\n")));

        assertEquals(CliException.USAGE_ERROR, refused.exitCode());
        assertEquals("Password rejected", refused.title());
        assertEquals("The password must have at least 20 characters; it has 19.", refused.detail());
    }

    @Test
    void minLengthAboveTheDefaultRaisesTheBar() {
        CliException refused = assertThrows(CliException.class,
                () -> command(24, null).hashNewPassword(input(TWENTY + "\n")));

        assertEquals("The password must have at least 24 characters; it has 20.", refused.detail());
    }

    @Test
    void passwordEqualToTheUserNameIsRefused() {
        CliException refused = assertThrows(CliException.class,
                () -> command(20, TWENTY).hashNewPassword(input(TWENTY + "\n")));

        assertEquals("The password must not be the same as the user name.", refused.detail());
    }

    @Test
    void windowsLineEndingIsNotPartOfThePassword() throws Exception {
        assertHashOf(TWENTY, command(20, null).hashNewPassword(input(TWENTY + "\r\n")));
    }

    @Test
    void lastLineWithoutALineBreakIsRead() throws Exception {
        assertHashOf(TWENTY, command(20, null).hashNewPassword(input(TWENTY)));
    }

    @Test
    void onlyTheFirstLineIsThePassword() throws Exception {
        assertHashOf(TWENTY, command(20, null).hashNewPassword(input(TWENTY + "\nsecond line\n")));
    }

    @Test
    void overlongStandardInputIsRefusedBeforeItIsHashed() {
        String overlong = "a".repeat(5000);

        CliException refused = assertThrows(CliException.class,
                () -> command(20, null).hashNewPassword(input(overlong + "\n")));

        assertEquals(CliException.USAGE_ERROR, refused.exitCode());
        assertEquals("Password rejected", refused.title());
        assertFalse(refused.detail().contains(overlong), refused::detail);
    }

    private static HashPasswordCommand command(int minLength, String username) {
        HashPasswordCommand command = new HashPasswordCommand();
        command.stdin = true;
        command.minLength = minLength;
        command.username = username;
        return command;
    }

    private static InputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertHashOf(String password, String hash) {
        Argon2idPhc phc = new Argon2idPhc(new SecureRandom());
        Argon2idPhc.Parsed parsed = phc.parse(hash).orElseThrow();
        assertArrayEquals(parsed.hash(), phc.derive(password.toCharArray(), parsed));
        parsed.clear();
    }
}
