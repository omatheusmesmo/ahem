package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.media.MediaOwnerDirectoryMigration;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.UserPurgeRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Removes what a user being deleted owns. Every phase can run again, so a run that stops half way, because the
 * process ended or the vault was unavailable, is finished by a later one. The user row goes last: while it is
 * there the deletion is not done.
 */
@ApplicationScoped
public class UserDeletionService {

    private static final Logger LOG = Logger.getLogger(UserDeletionService.class);
    private static final int BATCH = 50;

    private final OwnerScope ownerScope;

    private final UserPurgeRepository purge;
    private final AccountService accounts;
    private final MediaStore media;
    private final MediaOwnerDirectoryMigration mediaMigration;
    private final AuditService audit;
    private final UsersConfig config;
    private final Clock clock;

    public UserDeletionService(UserPurgeRepository purge, AccountService accounts, MediaStore media,
            MediaOwnerDirectoryMigration mediaMigration, AuditService audit, UsersConfig config, Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.config = config;
        this.purge = purge;
        this.accounts = accounts;
        this.media = media;
        this.mediaMigration = mediaMigration;
        this.audit = audit;
        this.clock = clock;
    }

    public void resumeAll() {
        purge.usersBeingDeleted(BATCH).forEach(this::resume);
    }

    /** Returns whether the user is gone. A {@code false} means that a later run has to finish. */
    public boolean resume(UUID userId) {
        return ownerScope.actingAs(userId, () -> remove(userId));
    }

    private boolean remove(UUID userId) {
        Optional<Instant> requested = purge.deletionRequestedAt(userId);
        if (requested.isEmpty() || !mediaMigration.isFinished()
                || purge.hasPublicationInFlight(userId, clock.instant())) {
            return false;
        }
        try {
            boolean giveUpOnKeys = requested.get().plus(config.deletionRevocationDeadline()).isBefore(clock.instant());
            purge.handOverQuotaUsage(userId);
            purge.detachRecordedSpend(userId);
            removeAccounts(userId, giveUpOnKeys);
            purge.unsharedMediaOutsideOwnDirectory(userId).forEach(media::delete);
            media.deleteOwnerDirectory(userId);
            purgeAndAudit(userId);
        } catch (RuntimeException failure) {
            LOG.warnf("Deletion of user %s stopped (%s); it is tried again", userId,
                    failure.getClass().getSimpleName());
            return false;
        }
        removeLateUploads(userId);
        return true;
    }

    @Transactional
    void purgeAndAudit(UUID userId) {
        if (purge.purge(userId)) {
            audit.recordInCurrentTransaction("system", "system", "USER_DELETED", userId.toString(), "SUCCESS", null);
        }
    }

    private void removeLateUploads(UUID userId) {
        try {
            media.deleteOwnerDirectory(userId);
        } catch (RuntimeException failure) {
            LOG.warnf("The media directory of the deleted user %s could not be removed again (%s)", userId,
                    failure.getClass().getSimpleName());
        }
    }

    private void removeAccounts(UUID userId, boolean giveUpOnKeys) {
        List<SocialAccount> page = accounts.list(userId, PageRequest.first(PageRequest.MAX_SIZE));
        while (!page.isEmpty()) {
            page.forEach(account -> remove(account, giveUpOnKeys));
            page = accounts.list(userId, PageRequest.first(PageRequest.MAX_SIZE));
        }
    }

    private void remove(SocialAccount account, boolean giveUpOnKeys) {
        if (!accounts.removeForDeletedUser(account, giveUpOnKeys)) {
            audit.record("system", "system", "USER_DELETION_REVOCATION_SKIPPED",
                    account.ownerId() + " (" + account.network() + " account " + account.id() + ")", "FAILURE", null);
        }
    }
}
