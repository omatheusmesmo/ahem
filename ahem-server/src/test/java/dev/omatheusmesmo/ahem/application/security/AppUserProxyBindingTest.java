package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyIdentity;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderLookup;
import dev.omatheusmesmo.ahem.domain.AppUser;

/**
 * The second factor step checks the binding again, because a pending challenge can be carried to another identity.
 */
class AppUserProxyBindingTest {

    @Test
    void theSecondFactorOfAnotherProxyIdentityIsRefusedWithoutCountingAgainstTheAccount() {
        AppUserRepository users = mock(AppUserRepository.class);
        AuditService audit = mock(AuditService.class);
        Instant now = Instant.now();
        AppUser user = new AppUser(UUID.randomUUID(), "admin", "hash", null, null, null, null, false, null, 1, 0,
                null, now, now);
        when(users.findById(user.id())).thenReturn(Optional.of(user));
        WebSecurityConfig config = mock(WebSecurityConfig.class);
        when(config.lockout()).thenReturn(mock(WebSecurityConfig.Lockout.class));
        AppUserService service = new AppUserService(users, mock(RecoveryCodeRepository.class),
                mock(PasswordHasher.class), mock(KeyProvider.class), mock(KeyProviderLookup.class), config, audit,
                mock(FailureWindowLimiter.class), bound -> Optional.of("owner@example.com"), Clock.systemUTC());

        Optional<AppUser> verified = service.verifySecondFactor(user.id(), "000000", "203.0.113.7",
                Optional.of(new ProxyIdentity(Optional.of("other@example.com"), Optional.empty())));

        assertTrue(verified.isEmpty());
        verify(users, never()).save(any());
        verify(audit).record("admin", "web", "LOGIN_PROXY_MISMATCH", "totp proxy=other@example.com", "DENIED",
                "203.0.113.7");
    }
}
