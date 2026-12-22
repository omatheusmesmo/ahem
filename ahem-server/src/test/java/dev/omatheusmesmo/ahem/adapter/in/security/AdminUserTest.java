package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AdminUserTest {

    private static final String PASSWORD = "correct horse battery staple";
    private static final String ARGON2_CLI_VECTOR = "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";

    private final Argon2idPasswordHasher hasher = new Argon2idPasswordHasher();

    @Test
    void hashMadeWithArgon2CliIsAccepted() {
        AdminUser admin = adminWith(Optional.of(ARGON2_CLI_VECTOR));

        assertTrue(admin.matches("matheus", PASSWORD.toCharArray()));
        assertFalse(admin.matches("matheus", "correct horse battery stapler".toCharArray()));
        assertFalse(admin.matches("someone-else", PASSWORD.toCharArray()));
    }

    @Test
    void distinguishesUtf8PasswordsLongerThanSeventyTwoBytes() {
        String prefix = "é".repeat(40);
        String first = prefix + "a";
        String second = prefix + "b";
        String encoded = hasher.hash(first.toCharArray(), 64, 1, 1);
        AdminUser admin = adminWith(Optional.of(encoded));

        assertTrue(hasher.isValidPhcHash(encoded));
        assertTrue(admin.matches("matheus", first.toCharArray()));
        assertFalse(admin.matches("matheus", second.toCharArray()));
    }

    @Test
    void nobodySignsInWhileNoPasswordHashIsConfigured() {
        assertFalse(adminWith(Optional.empty()).matches("matheus", PASSWORD.toCharArray()));
        assertFalse(adminWith(Optional.of(" ")).matches("matheus", PASSWORD.toCharArray()));
        assertFalse(adminWith(Optional.empty()).isAdmin("matheus"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "plain-text-password",
            "$2b$10$fDYNfPUu2d/y/pbmCemlHuJr3RtCzuBmABMDNa5OjsartdKI0fbdC",
            "$argon2i$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw",
            "$argon2id$v=19$m=19456,t=2,p=1$c2hvcnQ$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw",
            "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$c2hvcnRoYXNo",
            "$argon2id$v=19$m=262144,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw",
            "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA==$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw="
    })
    void malformedHashStopsTheStartupWithoutBeingQuoted(String hash) {
        AdminUser admin = adminWith(Optional.of(hash));

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> admin.onStart(null));

        assertTrue(refused.getMessage().contains("ahem.admin.password-hash"));
        assertFalse(refused.getMessage().contains(hash));
    }

    @Test
    void wellFormedOrAbsentHashLetsTheServerStart() {
        assertDoesNotThrow(() -> adminWith(Optional.of(ARGON2_CLI_VECTOR)).onStart(null));
        assertDoesNotThrow(() -> adminWith(Optional.empty()).onStart(null));
    }

    @Test
    void adminHoldsEveryRole() {
        AdminUser admin = adminWith(Optional.of(ARGON2_CLI_VECTOR));

        assertEquals(Set.of("reader", "editor", "approver", "admin"), admin.identity().getRoles());
        assertEquals("matheus", admin.identity().getPrincipal().getName());
    }

    private AdminUser adminWith(Optional<String> passwordHash) {
        return new AdminUser(new AdminConfig() {
            @Override
            public String username() {
                return "matheus";
            }

            @Override
            public Optional<String> passwordHash() {
                return passwordHash;
            }
        }, hasher);
    }
}
