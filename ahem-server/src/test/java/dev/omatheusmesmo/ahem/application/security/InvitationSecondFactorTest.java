package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.InvitationRepository;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.UserAccount;
import dev.omatheusmesmo.ahem.password.PasswordPolicy;

class InvitationSecondFactorTest {

    private final InvitationRepository invitations = mock(InvitationRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final LockdownService lockdown = mock(LockdownService.class);
    private final WebSecurityConfig security = mock(WebSecurityConfig.class, RETURNS_DEEP_STUBS);

    @Test
    void aRequiredSecondFactorThatIsMissingRefusesTheInvitationAndStoresNothing() {
        when(security.totp().required()).thenReturn(true);

        assertThrows(SecondFactorRequiredException.class, () -> inviteAs(false));

        verify(invitations, never()).save(any());
        verify(invitations, never()).revokePendingFor(any(), any());
    }

    @Test
    void anEnrolledAdministratorCanInvite() {
        when(security.totp().required()).thenReturn(true);

        assertNotNull(inviteAs(true).link());
    }

    @Test
    void anInstanceThatDoesNotRequireASecondFactorDoesNotAskForOne() {
        when(security.totp().required()).thenReturn(false);

        assertNotNull(inviteAs(false).link());
    }

    private CreatedInvitation inviteAs(boolean totpEnabled) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        AppUser creator = new AppUser(id, "admin", "hash", null, null, null, null, totpEnabled, null, 0, 0, null, now,
                now, UserAccount.bootstrapAdministrator(null));
        when(users.lockShared(id)).thenReturn(Optional.of(creator));
        when(lockdown.tryAllowNewGrant()).thenReturn(true);
        InvitationConfig config = mock(InvitationConfig.class);
        when(config.ttl()).thenReturn(Duration.ofDays(7));
        OAuthConfig publicUrl = mock(OAuthConfig.class);
        when(publicUrl.publicBaseUrl()).thenReturn("https://ahem.example.org");
        InvitationService service = new InvitationService(invitations, users, mock(AppUserService.class),
                mock(PasswordHasher.class), mock(PasswordPolicy.class), lockdown, mock(AuditService.class), config,
                publicUrl, security, Clock.systemUTC());
        return service.create("invited@example.org", Role.READER, id, "admin", "api-key", "127.0.0.1");
    }
}
