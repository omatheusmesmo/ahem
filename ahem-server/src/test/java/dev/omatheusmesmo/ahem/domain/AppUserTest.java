package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AppUserTest {

    private static final UUID ID = UUID.fromString("5f0c0a3e-6f0b-4b7e-9d0a-7f2f5c1f2a10");
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final String PASSWORD_HASH = "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";

    @Test
    void stringFormNeverCarriesThePasswordHashOrTheTotpSecret() {
        String printed = user(new byte[] { 11, 22, 33, 44 }).toString();

        assertFalse(printed.contains(PASSWORD_HASH), printed);
        assertFalse(printed.contains("argon2id"), printed);
        assertFalse(printed.contains("11, 22, 33, 44"), printed);
        assertTrue(printed.contains("passwordHash=***"), printed);
        assertTrue(printed.contains("totpSecret=***"), printed);
        assertTrue(printed.contains("username=matheus"), printed);
    }

    @Test
    void usersWithTheSameEncryptedSecretBytesAreEqual() {
        AppUser first = user(new byte[] { 11, 22, 33, 44 });
        AppUser second = user(new byte[] { 11, 22, 33, 44 });

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, user(new byte[] { 11, 22, 33, 45 }));
        assertNotEquals(first, user(null));
    }

    @Test
    void theEffectiveRolesAreTheIntersectionOfTheCredentialAndTheCeiling() {
        AppUser editor = user(null).withAccount(UserAccount.invited(null, "e@example.org", Role.EDITOR), NOW);

        assertEquals(EnumSet.of(Role.READER, Role.EDITOR), editor.effectiveRoles(Role.ADMIN.implied()));
        assertEquals(EnumSet.of(Role.READER), editor.effectiveRoles(Role.READER.implied()));
        assertFalse(editor.administersInstance(Role.ADMIN.implied()));
    }

    @Test
    void onlyAnAdminCredentialOfAnActiveAdministratorAdministersTheInstance() {
        AppUser admin = user(null);

        assertTrue(admin.administersInstance(Role.ADMIN.implied()));
        assertFalse(admin.administersInstance(Role.APPROVER.implied()));
        assertFalse(admin.disabled(NOW).administersInstance(Role.ADMIN.implied()));
    }

    private static AppUser user(byte[] totpSecretEnc) {
        return new AppUser(ID, "matheus", PASSWORD_HASH, "config", totpSecretEnc, new byte[] { 1, 2, 3 }, 1, true, 42L,
                3, 0, null, NOW, NOW, UserAccount.bootstrapAdministrator(null));
    }
}
