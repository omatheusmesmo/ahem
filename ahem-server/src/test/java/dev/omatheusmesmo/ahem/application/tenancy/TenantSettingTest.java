package dev.omatheusmesmo.ahem.application.tenancy;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * The tenant settings last one transaction. With a single pooled connection every step below runs on the same
 * database session, which is asserted through its process id.
 */
@QuarkusTest
@TestProfile(TenantSettingTest.OneConnection.class)
class TenantSettingTest {

    public static class OneConnection implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.datasource.jdbc.max-size", "1", "quarkus.datasource.jdbc.min-size", "1");
        }
    }

    private static final String READ = """
            select coalesce(current_setting('ahem.user_id', true), ''),
                   coalesce(current_setting('ahem.across_owners', true), ''),
                   pg_backend_pid()
            """;

    private record Seen(String user, String across, int session) {
    }

    @Inject
    OwnerScope scope;

    @Inject
    DataSource dataSource;

    @Inject
    EntityManager entityManager;

    @Test
    void theSettingsEndWithTheTransaction() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        Seen asFirst = scope.actingAs(first, () -> inTransaction());
        Seen asNobody = inTransaction();
        Seen asSecond = scope.actingAs(second, () -> inTransaction());
        Seen outsideTransaction = scope.actingAs(first, () -> read());

        assertEquals(new Seen(first.toString(), "", asFirst.session()), asFirst);
        assertEquals(new Seen("", "", asFirst.session()), asNobody);
        assertEquals(new Seen(second.toString(), "", asFirst.session()), asSecond);
        assertEquals(new Seen("", "", asFirst.session()), outsideTransaction);
    }

    @Test
    void aRolledBackTransactionLeavesNothingBehind() {
        assertThrows(IllegalArgumentException.class, () -> scope.acrossOwners(() -> {
            QuarkusTransaction.requiringNew().run(() -> {
                assertEquals("on", read().across());
                throw new IllegalArgumentException("roll back");
            });
            return null;
        }));

        assertEquals("", inTransaction().across());
    }

    @Test
    void aScopeOpenedInsideATransactionAppliesAndIsTakenBack() {
        UUID owner = UUID.randomUUID();
        List<Seen> seen = new ArrayList<>();

        scope.actingAs(owner, () -> {
            QuarkusTransaction.requiringNew().run(() -> {
                seen.add(read());
                seen.add(scope.acrossOwners(() -> read()));
                seen.add(read());
            });
            return null;
        });

        assertEquals("", seen.get(0).across());
        assertEquals("on", seen.get(1).across());
        assertEquals("", seen.get(1).user());
        assertEquals(seen.get(0), seen.get(2));
    }

    @Test
    void aScopeThatFailsIsTakenBackEvenWhenTheTransactionCanOnlyRollBack() {
        UUID owner = UUID.randomUUID();
        List<Seen> seen = new ArrayList<>();

        assertThrows(RuntimeException.class, () -> scope.actingAs(owner, () -> {
            QuarkusTransaction.requiringNew().run(() -> {
                assertThrows(IllegalArgumentException.class, () -> scope.acrossOwners(() -> {
                    QuarkusTransaction.setRollbackOnly();
                    throw new IllegalArgumentException("fail");
                }));
                seen.add(read());
            });
            throw new IllegalStateException("leave");
        }));

        assertEquals(owner.toString(), seen.getFirst().user());
        assertEquals("", seen.getFirst().across());
    }

    @Test
    void hibernateRunsOnTheSameSettings() {
        UUID owner = UUID.randomUUID();

        Object seen = scope.actingAs(owner, () -> QuarkusTransaction.requiringNew()
                .call(() -> entityManager.createNativeQuery("select current_setting('ahem.user_id', true)")
                        .getSingleResult()));

        assertEquals(owner.toString(), seen);
    }

    @Test
    void aRequestLeavesNothingForTheNextUserOfTheConnection() {
        given().header("Authorization", "Bearer " + SecurityTestResource.ADMIN_KEY)
                .when().get("/api/v1/series")
                .then().statusCode(200);

        Seen after = inTransaction();

        assertEquals("", after.user());
        assertEquals("", after.across());
    }

    @Test
    void concurrentVirtualThreadsNeverSeeEachOther() throws InterruptedException, ExecutionException {
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int index = 0; index < 200; index++) {
                UUID owner = UUID.randomUUID();
                results.add(pool.submit(() -> scope.actingAs(owner, () -> QuarkusTransaction.requiringNew().call(
                        () -> {
                            Seen before = read();
                            Thread.yield();
                            return before.user().equals(owner.toString()) && before.equals(read());
                        }))));
            }
            for (Future<Boolean> result : results) {
                assertEquals(Boolean.TRUE, result.get());
            }
        }
    }

    private Seen inTransaction() {
        return QuarkusTransaction.requiringNew().call(this::read);
    }

    private Seen read() {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(READ)) {
            rows.next();
            return new Seen(rows.getString(1), rows.getString(2), rows.getInt(3));
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
