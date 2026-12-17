package io.github.omatheusmesmo.ahem.adapter.in.security;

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

    @ParameterizedTest
    @ValueSource(strings = {
            "$2a$10$E7d2GBNWFVJQUgx4onO4Ve95hZJdoVWQhfvlz1SzLre8kGd.iE3lu",
            "$2b$10$fDYNfPUu2d/y/pbmCemlHuJr3RtCzuBmABMDNa5OjsartdKI0fbdC"
    })
    void hashMadeWithMkpasswdIsAccepted(String hash) {
        AdminUser admin = adminWith(Optional.of(hash));

        assertTrue(admin.matches("matheus", PASSWORD.toCharArray()));
        assertFalse(admin.matches("matheus", "correct horse battery stapler".toCharArray()));
        assertFalse(admin.matches("someone-else", PASSWORD.toCharArray()));
    }

    @Test
    void nobodySignsInWhileNoPasswordHashIsConfigured() {
        assertFalse(adminWith(Optional.empty()).matches("matheus", PASSWORD.toCharArray()));
        assertFalse(adminWith(Optional.of(" ")).matches("matheus", PASSWORD.toCharArray()));
        assertFalse(adminWith(Optional.empty()).isAdmin("matheus"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "plain-text-password", "$2b$10$tooshort",
            "{bcrypt}$2a$10$E7d2GBNWFVJQUgx4onO4Ve95hZJdoVWQhfvlz1SzLre8kGd.iE3lu" })
    void malformedHashStopsTheStartupWithoutBeingQuoted(String hash) {
        AdminUser admin = adminWith(Optional.of(hash));

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> admin.onStart(null));

        assertTrue(refused.getMessage().contains("ahem.admin.password-hash"));
        assertFalse(refused.getMessage().contains(hash));
    }

    @Test
    void wellFormedOrAbsentHashLetsTheServerStart() {
        adminWith(Optional.of("$2a$10$E7d2GBNWFVJQUgx4onO4Ve95hZJdoVWQhfvlz1SzLre8kGd.iE3lu")).onStart(null);
        adminWith(Optional.empty()).onStart(null);
    }

    @Test
    void adminHoldsEveryRole() {
        AdminUser admin = adminWith(Optional.of("$2a$10$E7d2GBNWFVJQUgx4onO4Ve95hZJdoVWQhfvlz1SzLre8kGd.iE3lu"));

        assertEquals(Set.of("reader", "editor", "approver", "admin"), admin.identity().getRoles());
        assertEquals("matheus", admin.identity().getPrincipal().getName());
    }

    private static AdminUser adminWith(Optional<String> passwordHash) {
        return new AdminUser(new AdminConfig() {
            @Override
            public String username() {
                return "matheus";
            }

            @Override
            public Optional<String> passwordHash() {
                return passwordHash;
            }
        });
    }
}
