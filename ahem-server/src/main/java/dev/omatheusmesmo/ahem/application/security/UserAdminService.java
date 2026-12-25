package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.ApiKeyRepository;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.DeviceAuthorizationRepository;
import dev.omatheusmesmo.ahem.application.port.InvitationRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthAuthorizationCodeRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.application.port.UserPurgeRepository;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;

/**
 * What an instance administrator does to other users: list them, change their role ceiling, disable and enable
 * them. None of it gives access to their content. A lock down refuses what gives access, raising a ceiling and
 * enabling a user, and allows what takes it away.
 */
@ApplicationScoped
public class UserAdminService {

    private static final String REVOCATION_REASON = "user_disabled";

    private final AppUserRepository users;
    private final ApiKeyRepository apiKeys;
    private final OAuthGrantRepository grants;
    private final OAuthTokenRepository tokens;
    private final OAuthAuthorizationCodeRepository codes;
    private final DeviceAuthorizationRepository devices;
    private final InvitationRepository invitations;
    private final UserPurgeRepository purge;
    private final LockdownService lockdown;
    private final AuditService audit;
    private final Clock clock;

    public UserAdminService(AppUserRepository users, ApiKeyRepository apiKeys, OAuthGrantRepository grants,
            OAuthTokenRepository tokens, OAuthAuthorizationCodeRepository codes, DeviceAuthorizationRepository devices,
            InvitationRepository invitations,
            UserPurgeRepository purge, LockdownService lockdown, AuditService audit, Clock clock) {
        this.purge = purge;
        this.users = users;
        this.apiKeys = apiKeys;
        this.grants = grants;
        this.tokens = tokens;
        this.codes = codes;
        this.devices = devices;
        this.invitations = invitations;
        this.lockdown = lockdown;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public List<AppUser> list(PageRequest page) {
        return users.findPage(page);
    }

    @Transactional
    public AppUser get(UUID id) {
        return users.findById(id).orElseThrow(() -> new ResourceNotFoundException("There is no user " + id));
    }

    @Transactional
    public Optional<String> usernameOf(UUID id) {
        return users.findById(id).map(AppUser::username);
    }

    /**
     * Changes the highest role the user can act with.
     *
     * @throws LockdownActiveException when the ceiling would be raised while locked down
     */
    @Transactional
    public AppUser changeRoleCeiling(UUID id, Role ceiling, String actor, String actorType, String clientAddress) {
        AppUser user = get(id);
        if (user.account().roleCeiling() == ceiling) {
            return user;
        }
        if (ceiling.compareTo(user.account().roleCeiling()) > 0) {
            requireNewAccessAllowed();
        }
        String change = user.account().roleCeiling().roleName() + " to " + ceiling.roleName();
        AppUser saved = users.save(user.withAccount(user.account().withRoleCeiling(ceiling), clock.instant()));
        audit.recordInCurrentTransaction(actor, actorType, "USER_ROLE_CHANGED", id + " " + change, "SUCCESS",
                clientAddress);
        return saved;
    }

    /**
     * Ends the web sessions of the user and revokes their API keys, OAuth grants and tokens, pending authorization
     * codes and the pending invitations they created, all in one transaction. {@link #enable} brings none of them
     * back. The user row is locked first, so that a credential being issued at the same time is either refused or
     * committed before the revocation and therefore revoked by it.
     */
    @Transactional
    public AppUser disable(UUID id, String actor, String actorType, String clientAddress) {
        List<AppUser> activeAdmins = users.lockActiveInstanceAdmins();
        AppUser user = users.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no user " + id));
        if (!user.isActive()) {
            return user;
        }
        if (user.isInstanceAdmin() && activeAdmins.size() <= 1) {
            throw new LastInstanceAdminException();
        }
        Instant now = clock.instant();
        AppUser saved = users.save(user.disabled(now));
        String revoked = revokeEverything(id, now);
        audit.recordInCurrentTransaction(actor, actorType, "USER_DISABLED", id + " (" + revoked + ")", "SUCCESS",
                clientAddress);
        return saved;
    }

    /**
     * Marks the user for deletion, cuts them off like {@link #disable} does and cancels what they had queued.
     * {@link UserDeletionService} removes what they own. Asking again for a user already being deleted changes
     * nothing.
     */
    @Transactional
    public void requestDeletion(UUID id, UUID actingUserId, String actor, String actorType, String clientAddress) {
        List<AppUser> activeAdmins = users.lockActiveInstanceAdmins();
        AppUser user = users.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no user " + id));
        if (id.equals(actingUserId)) {
            throw new UserDeletionRefusedException("You cannot delete your own user");
        }
        if (user.isInstanceAdmin() && activeAdmins.stream().allMatch(admin -> admin.id().equals(id))) {
            throw new LastInstanceAdminException();
        }
        if (user.isBeingDeleted()) {
            return;
        }
        Instant now = clock.instant();
        users.save(user.deleting(now));
        String revoked = revokeEverything(id, now);
        int cancelled = purge.cancelQueuedPublications(id, now);
        purge.dropPendingAuthorizations(id);
        audit.recordInCurrentTransaction(actor, actorType, "USER_DELETION_REQUESTED",
                id + " (publications cancelled: " + cancelled + ", " + revoked + ")", "SUCCESS", clientAddress);
    }

    private String revokeEverything(UUID id, Instant now) {
        int codesConsumed = codes.consumeAllForOwner(id, now) + devices.denyAllForOwner(id);
        int tokensRevoked = tokens.revokeAllForOwner(id, now);
        int grantsRevoked = grants.revokeAllForOwner(id, now, REVOCATION_REASON);
        int keysRevoked = apiKeys.revokeAllForOwner(id, now);
        int invitationsRevoked = invitations.revokePendingCreatedBy(id, now);
        return "API keys revoked: " + keysRevoked + ", OAuth grants: " + grantsRevoked + ", tokens: " + tokensRevoked
                + ", codes: " + codesConsumed + ", invitations: " + invitationsRevoked;
    }

    /**
     * Lets a disabled user sign in again. Enabling a user who is active changes nothing.
     *
     * @throws LockdownActiveException while locked down
     */
    @Transactional
    public AppUser enable(UUID id, String actor, String actorType, String clientAddress) {
        AppUser user = users.lockForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no user " + id));
        if (user.isBeingDeleted()) {
            throw new UserDeletionRefusedException("This user is being deleted and cannot be enabled again");
        }
        if (user.isActive()) {
            return user;
        }
        requireNewAccessAllowed();
        AppUser saved = users.save(user.enabled(clock.instant()));
        audit.recordInCurrentTransaction(actor, actorType, "USER_ENABLED", id.toString(), "SUCCESS", clientAddress);
        return saved;
    }

    private void requireNewAccessAllowed() {
        if (!lockdown.tryAllowNewGrant()) {
            throw new LockdownActiveException();
        }
    }
}
