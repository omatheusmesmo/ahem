package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static dev.omatheusmesmo.ahem.support.TenantRows.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.support.TenantRows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Queries without any user filter, run as the runtime role, against two users with a row in every table.
 */
@QuarkusTest
class RowLevelSecurityTest {

    private static final Set<String> WITHOUT_USER_ROWS = Set.of("flyway_schema_history", "lockdown", "oauth_client");

    private static final String PUBLIC_TABLES = """
            select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
            where n.nspname = 'public' and c.relkind in ('r', 'p')
            """;

    private static final String PROTECTED = PUBLIC_TABLES + """
              and c.relrowsecurity and c.relforcerowsecurity
              and exists (select 1 from pg_policy p where p.polrelid = c.oid)
            """;

    private static final String REFUSED = "42501";

    @Inject
    OwnerScope scope;

    @Inject
    EntityManager entityManager;

    private TenantRows first;

    private TenantRows second;

    @BeforeEach
    void insertTwoUsers() throws SQLException {
        first = TenantRows.insert();
        second = TenantRows.insert();
    }

    @AfterEach
    void removeThem() throws SQLException {
        first.delete();
        second.delete();
    }

    @Test
    void everyTableIsProtectedUnlessItHoldsNothingOfAUser() throws SQLException {
        Set<String> unprotected = new TreeSet<>(query(PUBLIC_TABLES));
        unprotected.removeAll(query(PROTECTED));

        assertEquals(new TreeSet<>(WITHOUT_USER_ROWS), unprotected);
        assertEquals(List.of(), query("""
                select table_name from information_schema.columns
                where table_schema = 'public' and column_name in ('owner_user_id', 'user_id', 'actor_user_id')
                  and table_name in ('flyway_schema_history', 'lockdown', 'oauth_client')
                """));
    }

    @Test
    void aUserReadsOnlyTheirOwnRowsFromEveryTable() throws SQLException {
        for (String table : query(PROTECTED)) {
            List<String> seen = scope.actingAs(first.user(), () -> readAll(table));

            assertTrue(seen.stream().anyMatch(row -> mentions(row, first)), table + " hides the user's own row");
            assertFalse(seen.stream().anyMatch(row -> mentions(row, second)), table + " shows another user's row");
        }
    }

    @Test
    void workWithoutAUserReadsNothing() throws SQLException {
        for (String table : query(PROTECTED)) {
            assertEquals(List.of(), readAll(table), table);
        }
    }

    @Test
    void workAcrossUsersReadsBoth() throws SQLException {
        for (String table : query(PROTECTED)) {
            List<String> seen = scope.acrossOwners(() -> readAll(table));

            assertTrue(seen.stream().anyMatch(row -> mentions(row, first))
                    && seen.stream().anyMatch(row -> mentions(row, second)), table);
        }
    }

    @Test
    void anInstanceAdministratorSeesAccountsButNoContent() {
        assertTrue(readAsAdministrator("api_key").stream().anyMatch(row -> mentions(row, second)));
        assertTrue(readAsAdministrator("app_user").stream().anyMatch(row -> mentions(row, second)));
        assertEquals(List.of(), readAsAdministrator("publication"));
        assertEquals(List.of(), readAsAdministrator("social_account"));
        assertEquals(List.of(), readAsAdministrator("media_asset"));
        assertEquals(List.of(), readAsAdministrator("passkey_credential"));
    }

    @Test
    void aUserCannotChangeOrDeleteTheRowsOfAnother() {
        scope.actingAs(first.user(), () -> {
            assertEquals(0, change("update series set title = 'taken' where id = '" + second.series() + "'"));
            assertEquals(0, change("delete from publication where id = '" + second.publication() + "'"));
            assertEquals(0, change("delete from publication_item where id = '" + second.item() + "'"));
            return null;
        });
    }

    @Test
    void aUserCannotWriteARowForAnother() {
        assertRefused(first.user(), "insert into series (id, owner_user_id, slug, title) values (gen_random_uuid(), '"
                + second.user() + "', 'planted', 'Planted')");
        assertRefused(first.user(), "insert into post (id, series_id, ordinal, slug, title) values"
                + " (gen_random_uuid(), '" + second.series() + "', 9, 'planted', 'Planted')");
        assertRefused(first.user(), "update series set owner_user_id = '" + second.user() + "' where id = '"
                + first.series() + "'");
    }

    @Test
    void anyoneMayAppendToTheAuditLog() throws SQLException {
        UUID event = UUID.randomUUID();

        assertEquals(1, change("insert into audit_event (id, at, actor, actor_type, action, outcome) values ('"
                + event + "', now(), 'unverified', 'test', 'TEST_SEED', 'SUCCESS')"));
        TenantRows.execute("delete from audit_event where id = '" + event + "'");
    }

    private void assertRefused(UUID user, String sql) {
        RuntimeException refused = assertThrows(RuntimeException.class,
                () -> scope.actingAs(user, () -> change(sql)), sql);
        Throwable cause = refused;
        while (cause != null && !(cause instanceof SQLException)) {
            cause = cause.getCause();
        }
        assertEquals(REFUSED, cause instanceof SQLException failure ? failure.getSQLState() : null, sql);
    }

    private static boolean mentions(String row, TenantRows owner) {
        return owner.ids().stream().anyMatch(id -> row.contains(id.toString()));
    }

    private int change(String sql) {
        return QuarkusTransaction.requiringNew()
                .call(() -> entityManager.createNativeQuery(sql).executeUpdate());
    }

    private List<String> readAll(String table) {
        return QuarkusTransaction.requiringNew().call(() -> select(table));
    }

    private List<String> readAsAdministrator(String table) {
        return QuarkusTransaction.requiringNew().call(() -> {
            entityManager.createNativeQuery("select set_config('ahem.instance_admin', 'on', true)").getSingleResult();
            return select(table);
        });
    }

    private List<String> select(String table) {
        return entityManager.createNativeQuery("select to_jsonb(t)::text from " + table + " t", String.class)
                .getResultList()
                .stream()
                .map(Object::toString)
                .toList();
    }
}
