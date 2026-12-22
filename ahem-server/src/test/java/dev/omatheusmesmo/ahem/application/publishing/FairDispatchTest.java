package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The claim query shares the dispatcher between users. The publications are due long before the ones of any other
 * test, so that they are the oldest work in the shared database.
 */
@AcrossOwners
@QuarkusTest
class FairDispatchTest {

    private static final Instant DUE = Instant.parse("2001-01-01T00:00:00Z");
    private static final Instant NOW = DUE.plus(Duration.ofDays(1));

    private final List<UUID> createdAccounts = new ArrayList<>();
    private final List<UUID> createdUsers = new ArrayList<>();

    @Inject
    PublicationClaimRepository claims;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    EntityManager entityManager;

    @AfterEach
    void cleanUp() {
        QuarkusTransaction.requiringNew().run(() -> {
            for (UUID account : createdAccounts) {
                entityManager.createNativeQuery("delete from publication where account_id = :id")
                        .setParameter("id", account).executeUpdate();
                entityManager.createNativeQuery("delete from social_account where id = :id")
                        .setParameter("id", account).executeUpdate();
            }
            for (UUID user : createdUsers) {
                entityManager.createNativeQuery("delete from app_user where id = :id")
                        .setParameter("id", user).executeUpdate();
            }
        });
        createdAccounts.clear();
        createdUsers.clear();
    }

    @Test
    void aSecondUserIsServedWhileTheFirstHasHundredsQueued() {
        UUID busy = Owners.admin();
        UUID quiet = insertUser();
        UUID busyAccount = insertAccount(busy, "ext-" + UUID.randomUUID());
        List<UUID> backlog = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            backlog.add(insertApproved(busy, busyAccount, DUE));
        }
        for (int i = 0; i < 10; i++) {
            backlog.add(insertApproved(busy, insertAccount(busy, "ext-" + UUID.randomUUID()), DUE));
        }
        UUID waiting = insertApproved(quiet, insertAccount(quiet, "ext-" + UUID.randomUUID()), DUE.plusSeconds(60));

        List<UUID> claimed = claim(8);

        assertTrue(claimed.contains(waiting));
        long fromBacklog = claimed.stream().filter(backlog::contains).count();
        assertTrue(fromBacklog >= 1 && fromBacklog <= 4, "claimed from the backlog: " + fromBacklog);
    }

    @Test
    void twoUsersOfOneChannelTakeTurnsAndOnlyOnePublicationOfItRuns() {
        UUID first = insertUser();
        UUID second = insertUser();
        String channel = "ext-" + UUID.randomUUID();
        UUID firstAccount = insertAccount(first, channel);
        UUID secondAccount = insertAccount(second, channel);
        List<UUID> ofFirst = List.of(insertApproved(first, firstAccount, DUE),
                insertApproved(first, firstAccount, DUE.plusSeconds(1)));
        UUID ofSecond = insertApproved(second, secondAccount, DUE.plusSeconds(2));
        List<UUID> all = new ArrayList<>(ofFirst);
        all.add(ofSecond);

        Set<UUID> owners = new HashSet<>();
        for (int tick = 0; tick < 2; tick++) {
            List<UUID> claimed = claim(50).stream().filter(all::contains).toList();
            assertEquals(1, claimed.size());
            owners.add(ofSecond.equals(claimed.getFirst()) ? second : first);
            finish(claimed.getFirst());
        }

        assertEquals(Set.of(first, second), owners);
    }

    @Test
    void moreUsersThanSlotsAreAllServedInTurn() {
        List<UUID> waiting = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID user = insertUser();
            UUID account = insertAccount(user, "ext-" + UUID.randomUUID());
            waiting.add(insertApproved(user, account, DUE.plusSeconds(i)));
            insertApproved(user, account, DUE.plusSeconds(100L + i));
        }

        Set<UUID> served = new HashSet<>();
        for (int tick = 0; tick < 3; tick++) {
            List<UUID> claimed = claim(3);
            claimed.stream().filter(waiting::contains).forEach(served::add);
            claimed.forEach(this::release);
        }

        assertEquals(Set.copyOf(waiting), served);
    }

    @Test
    void thePublicationsOfADisabledUserWaitUntilTheyAreEnabledAgain() {
        UUID user = insertUser();
        UUID publication = insertApproved(user, insertAccount(user, "ext-" + UUID.randomUUID()), DUE);
        setStatus(user, "DISABLED");

        assertTrue(!claim(50).contains(publication));

        setStatus(user, "ACTIVE");
        assertTrue(claim(50).contains(publication));
    }

    private List<UUID> claim(int limit) {
        return claims.claimDuePublicationsAcrossOwners(NOW, false, "fair-test", NOW.plusSeconds(120), limit);
    }

    private void release(UUID publication) {
        claims.releaseLease(publication);
    }

    private void finish(UUID publication) {
        QuarkusTransaction.requiringNew().run(() -> entityManager
                .createNativeQuery(
                        "update publication set status = 'PUBLISHED', locked_until = null, locked_by = null"
                                + " where id = :id")
                .setParameter("id", publication)
                .executeUpdate());
    }

    private void setStatus(UUID user, String status) {
        QuarkusTransaction.requiringNew().run(() -> entityManager
                .createNativeQuery("update app_user set status = :status where id = :id")
                .setParameter("status", status)
                .setParameter("id", user)
                .executeUpdate());
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> entityManager.createNativeQuery("""
                insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts,
                    created_at, updated_at, instance_role, role_ceiling, status)
                values (:id, :username, '!', false, 1, 0, now(), now(), 'USER', 'APPROVER', 'ACTIVE')
                """)
                .setParameter("id", id)
                .setParameter("username", "fair-" + id)
                .executeUpdate());
        createdUsers.add(id);
        return id;
    }

    private UUID insertAccount(UUID owner, String externalId) {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, owner, Network.X, externalId, "@fair-" + id, "Fairness",
                AccountStatus.ACTIVE, DUE, DUE));
        createdAccounts.add(id);
        return id;
    }

    private UUID insertApproved(UUID owner, UUID account, Instant scheduledAt) {
        UUID id = UUID.randomUUID();
        publications.save(Publication
                .draft(id, owner, null, account, PublicationFormat.X_THREAD, false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), DUE)
                .scheduledFor(scheduledAt, DUE)
                .transitionTo(PublicationStatus.SCHEDULED, DUE)
                .transitionTo(PublicationStatus.APPROVED, DUE));
        return id;
    }
}
