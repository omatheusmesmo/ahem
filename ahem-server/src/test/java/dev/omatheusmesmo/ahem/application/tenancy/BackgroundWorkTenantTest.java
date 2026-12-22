package dev.omatheusmesmo.ahem.application.tenancy;

import static dev.omatheusmesmo.ahem.support.TenantRows.execute;
import static dev.omatheusmesmo.ahem.support.TenantRows.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.metrics.MetricsCollectionJob;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.retention.RetentionService;
import dev.omatheusmesmo.ahem.application.security.UserDeletionService;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.TenantRows;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The background work, started from a thread that has no user and no scope of its own, as the scheduler starts it.
 * Every effect is read back as the owner of the database, so nothing here can hide a missing scope.
 */
@QuarkusTest
class BackgroundWorkTenantTest {

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    MetricsCollectionJob metrics;

    @Inject
    RetentionService retention;

    @Inject
    UserDeletionService deletions;

    @Inject
    AccountService accounts;

    @Inject
    FakePublisher publisher;

    private TenantRows first;

    private TenantRows second;

    @BeforeEach
    void insertTwoUsers() throws SQLException {
        publisher.reset();
        metrics.resetRetryState();
        first = TenantRows.insert();
        second = TenantRows.insert();
    }

    @AfterEach
    void removeThem() throws SQLException {
        first.delete();
        second.delete();
    }

    @Test
    void oneRunPublishesForBothUsersAndThenCollectsTheirMetrics() throws SQLException {
        for (TenantRows owner : List.of(first, second)) {
            execute("update social_account set status = 'ACTIVE' where id = '" + owner.account() + "'",
                    "delete from publication_item_media where item_id = '" + owner.item() + "'",
                    "delete from publication_step where publication_id = '" + owner.publication() + "'",
                    "delete from metric_snapshot where publication_id = '" + owner.publication() + "'",
                    "update publication set status = 'APPROVED', approved_at = now(),"
                            + " scheduled_at = now() - interval '1 minute' where id = '" + owner.publication() + "'");
        }

        for (int run = 0; run < 20 && !"PUBLISHED PUBLISHED".equals(statuses()); run++) {
            dispatcher.dispatchDue();
        }

        assertEquals("PUBLISHED PUBLISHED", statuses());

        for (TenantRows owner : List.of(first, second)) {
            execute("update publication set published_at = now() - interval '3 days' where id = '"
                    + owner.publication() + "'");
        }
        for (int run = 0; run < 20 && (snapshots(first) == 0 || snapshots(second) == 0); run++) {
            metrics.collectDue();
        }

        assertTrue(snapshots(first) > 0 && snapshots(second) > 0);
    }

    @Test
    void retentionRemovesTheExpiredRowsOfEveryUser() throws SQLException {
        for (TenantRows owner : List.of(first, second)) {
            execute("update oauth_pending set expires_at = now() - interval '30 days' where owner_user_id = '"
                    + owner.user() + "'");
        }

        retention.purge();

        assertEquals(List.of("0"), query("select count(*) from oauth_pending where owner_user_id in ('"
                + first.user() + "', '" + second.user() + "')"));
    }

    @Test
    void theAccountHealthCheckCountsTheAccountsOfEveryUser() throws SQLException {
        execute("delete from credential where owner_user_id in ('" + first.user() + "', '" + second.user() + "')");
        Set<UUID> seen = new HashSet<>();
        for (int page = 0;; page++) {
            List<AccountHealth> batch = accounts.healthAcrossOwners(new PageRequest(page, PageRequest.MAX_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            batch.forEach(health -> seen.add(health.account().id()));
        }

        assertTrue(seen.contains(first.account()) && seen.contains(second.account()));
    }

    @Test
    void deletingOneUserLeavesTheOtherWhole() throws SQLException {
        execute("update app_user set status = 'DELETING', disabled_at = now() where id = '" + second.user() + "'");

        assertTrue(deletions.resume(second.user()));

        assertEquals(List.of(), query("select id::text from app_user where id = '" + second.user() + "'"));
        assertEquals(List.of("0"), query("select count(*) from series where owner_user_id = '" + second.user() + "'"));
        assertEquals(List.of("1"), query("select count(*) from series where owner_user_id = '" + first.user() + "'"));
        assertEquals(List.of("1"),
                query("select count(*) from publication where owner_user_id = '" + first.user() + "'"));
    }

    private String statuses() throws SQLException {
        return String.join(" ", query("select status from publication where id in ('" + first.publication() + "', '"
                + second.publication() + "')"));
    }

    private int snapshots(TenantRows owner) throws SQLException {
        return Integer.parseInt(query("select count(*) from metric_snapshot where publication_id = '"
                + owner.publication() + "'").getFirst());
    }
}
