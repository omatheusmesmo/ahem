package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.vault.AesGcmCipher;
import dev.omatheusmesmo.ahem.application.vault.EncryptedCredentialVault;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class VaultMigrationTest {

    private static final String MIGRATE = "/api/v1/admin/vault/migrate";
    private static final String AUDIT = "/api/v1/admin/audit";
    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";
    private static final int RETIRED_KEY_VERSION = 1;

    @Test
    void migrateMovesStaleCredentialsIdempotentlyAndAudits() throws Exception {
        UUID account = UUID.randomUUID();
        String token = "migrate-" + UUID.randomUUID();
        byte[] originalNonce;
        try (Connection database = database()) {
            insertAccount(database, account);
            originalNonce = insertCredential(database, account, CredentialKind.ACCESS_TOKEN, token,
                    SecurityTestResource.VAULT_KEY_1, RETIRED_KEY_VERSION);
        }

        ApiKeys.asAdmin()
                .when().post(MIGRATE + "?sourceProvider=config")
                .then()
                .statusCode(200)
                .body("targetProvider", equalTo("config"))
                .body("targetKeyVersion", equalTo(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION))
                .body("credentialsMigrated", greaterThanOrEqualTo(1))
                .body("remaining", equalTo(0));

        try (Connection database = database();
                PreparedStatement select = database.prepareStatement(
                        "select provider, ciphertext, nonce, key_version, owner_user_id from credential where account_id = ? and kind = ?")) {
            select.setObject(1, account);
            select.setString(2, CredentialKind.ACCESS_TOKEN.name());
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next());
                assertEquals("config", row.getString("provider"));
                assertEquals(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION, row.getInt("key_version"));
                assertFalse(Arrays.equals(originalNonce, row.getBytes("nonce")));
                byte[] plaintext = AesGcmCipher.decrypt(key(SecurityTestResource.VAULT_KEY_2), row.getBytes("ciphertext"),
                        row.getBytes("nonce"),
                        EncryptedCredentialVault.associatedData(row.getObject("owner_user_id", UUID.class), account,
                                CredentialKind.ACCESS_TOKEN));
                assertEquals(token, new String(plaintext, StandardCharsets.UTF_8));
            }
        }

        ApiKeys.asAdmin()
                .when().post(MIGRATE + "?sourceProvider=config")
                .then()
                .statusCode(200)
                .body("credentialsMigrated", equalTo(0))
                .body("remaining", equalTo(0));

        ApiKeys.asAdmin()
                .when().get(AUDIT)
                .then()
                .statusCode(200)
                .body("action", hasItem("VAULT_MIGRATED"));
    }

    @Test
    void onlyAnAdminMigrates() {
        given()
                .when().post(MIGRATE)
                .then().statusCode(401);
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .when().post(MIGRATE)
                .then()
                .statusCode(403)
                .contentType("application/problem+json");
    }

    protected Map<String, String> datasource() {
        Config config = ConfigProvider.getConfig();
        return Map.of(
                URL, config.getValue(URL, String.class),
                USERNAME, config.getValue(USERNAME, String.class),
                PASSWORD, config.getValue(PASSWORD, String.class));
    }

    private Connection database() throws SQLException {
        Map<String, String> datasource = datasource();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(datasource.get(URL), credentials);
    }

    private static void insertAccount(Connection database, UUID id) throws SQLException {
        try (PreparedStatement insert = database.prepareStatement(
                "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'ACTIVE', ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.now());
            insert.setObject(1, id);
            insert.setString(2, "external-" + id);
            insert.setString(3, "handle-" + id);
            insert.setTimestamp(4, now);
            insert.setTimestamp(5, now);
            insert.executeUpdate();
        }
    }

    private static byte[] insertCredential(Connection database, UUID account, CredentialKind kind, String token,
            String encodedKey, int keyVersion) throws Exception {
        AesGcmCipher.Sealed sealed = AesGcmCipher.encrypt(key(encodedKey), token.getBytes(StandardCharsets.UTF_8),
                EncryptedCredentialVault.associatedData(account, kind), new SecureRandom());
        try (PreparedStatement insert = database.prepareStatement(
                "insert into credential (owner_user_id, id, account_id, kind, provider, ciphertext, nonce, key_version, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, 'config', ?, ?, ?, ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.now());
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, account);
            insert.setString(3, kind.name());
            insert.setBytes(4, sealed.ciphertext());
            insert.setBytes(5, sealed.nonce());
            insert.setInt(6, keyVersion);
            insert.setTimestamp(7, now);
            insert.setTimestamp(8, now);
            insert.executeUpdate();
        }
        return sealed.nonce();
    }

    private static SecretKey key(String encoded) {
        return new SecretKeySpec(Base64.getDecoder().decode(encoded), "AES");
    }
}
