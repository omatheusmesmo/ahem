package dev.omatheusmesmo.ahem.application.security.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.UserAccount;

class UserEmailBindingTest {

    private final AppUserRepository users = mock(AppUserRepository.class);

    @Test
    void theConfiguredAddressBindsTheBootstrapAdministratorOnly() {
        AppUser admin = user("stored-admin@example.com");
        AppUser invited = user("invited@example.com");
        when(users.findBootstrapAdmin()).thenReturn(Optional.of(admin));
        UserEmailBinding binding = binding(Optional.of("configured@example.com"));

        assertEquals(Optional.of("configured@example.com"), binding.boundEmail(admin));
        assertEquals(Optional.of("invited@example.com"), binding.boundEmail(invited));
    }

    @Test
    void withoutAConfiguredAddressEveryUserIsBoundToTheirOwn() {
        UserEmailBinding binding = binding(Optional.empty());

        assertEquals(Optional.of("someone@example.com"), binding.boundEmail(user("someone@example.com")));
        assertEquals(Optional.empty(), binding.boundEmail(user(null)));
    }

    private UserEmailBinding binding(Optional<String> adminEmail) {
        ProxyAssertionSettings settings = mock(ProxyAssertionSettings.class);
        when(settings.adminEmail()).thenReturn(adminEmail);
        return new UserEmailBinding(settings, users);
    }

    private static AppUser user(String email) {
        Instant now = Instant.now();
        return new AppUser(UUID.randomUUID(), "user", "hash", null, null, null, null, false, null, 1, 0, null, now,
                now, UserAccount.invited(null, email, Role.EDITOR));
    }
}
