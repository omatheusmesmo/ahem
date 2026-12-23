package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.not;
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

/**
 * Credentials never travel over the API, so these tests put an encrypted row straight into the
 * database, the way an older version of the server would have left it, and read it back the same way.
 */
@QuarkusTest
class VaultRotationTest {

    private static final String ROTATE = "/api/v1/admin/vault/rotate";
    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";
    private static final int RETIRED_KEY_VERSION = 1;
    private static final int REMOVED_KEY_VERSION = 9;

    @Test
    void credentialStoredUnderARetiredKeyIsMovedToTheActiveKey() throws Exception {
        UUID account = UUID.randomUUID();
        String token = "refresh-" + UUID.randomUUID();
        byte[] originalNonce;
        try (Connection database = database()) {
            removeWhatAnInterruptedRunLeft(database);
            insertAccount(database, account);
            originalNonce = insertCredential(database, account, CredentialKind.REFRESH_TOKEN, token,
                    SecurityTestResource.VAULT_KEY_1, RETIRED_KEY_VERSION);
        }

        ApiKeys.asAdmin()
                .when().post(ROTATE)
                .then()
                .statusCode(200)
                .body("activeKeyVersion", equalTo(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION))
                .body("reencrypted", greaterThanOrEqualTo(1));

        try (Connection database = database();
                PreparedStatement select = database.prepareStatement(
                        "select ciphertext, nonce, key_version, owner_user_id from credential where account_id = ? and kind = ?")) {
            select.setObject(1, account);
            select.setString(2, CredentialKind.REFRESH_TOKEN.name());
            try (ResultSet row = select.executeQuery()) {
                assertTrue(row.next());
                assertEquals(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION, row.getInt("key_version"));
                assertFalse(Arrays.equals(originalNonce, row.getBytes("nonce")));
                byte[] plaintext = AesGcmCipher.decrypt(key(SecurityTestResource.VAULT_KEY_2), row.getBytes("ciphertext"),
                        row.getBytes("nonce"),
                        EncryptedCredentialVault.associatedData(row.getObject("owner_user_id", UUID.class), account,
                                CredentialKind.REFRESH_TOKEN));
                assertEquals(token, new String(plaintext, StandardCharsets.UTF_8));
                assertFalse(row.next());
            }
        }

        ApiKeys.asAdmin()
                .when().post(ROTATE)
                .then()
                .statusCode(200)
                .body("reencrypted", equalTo(0));
    }

    @Test
    void rotationIsRefusedWhileACredentialNeedsAKeyThatWasRemoved() throws Exception {
        UUID account = UUID.randomUUID();
        try (Connection database = database()) {
            removeWhatAnInterruptedRunLeft(database);
            insertAccount(database, account);
            insertCredential(database, account, CredentialKind.ACCESS_TOKEN, "orphaned",
                    SecurityTestResource.VAULT_KEY_1, REMOVED_KEY_VERSION);
            try {
                ApiKeys.asAdmin()
                        .when().post(ROTATE)
                        .then()
                        .statusCode(409)
                        .contentType("application/problem+json")
                        .body("title", equalTo("Vault key missing"))
                        .body("detail", containsString("ahem.vault.keys." + REMOVED_KEY_VERSION))
                        .body("detail", not(containsString(SecurityTestResource.VAULT_KEY_1)));
            } finally {
                try (PreparedStatement delete = database
                        .prepareStatement("delete from social_account where id = ?")) {
                    delete.setObject(1, account);
                    delete.executeUpdate();
                }
            }
        }
    }

    @Test
    void onlyAnAdminRotates() {
        given()
                .when().post(ROTATE)
                .then().statusCode(401);
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .when().post(ROTATE)
                .then()
                .statusCode(403)
                .contentType("application/problem+json");
    }

    /**
     * Where the database of the application under test is. The integration test overrides it, because
     * there the application runs in another process.
     */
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

    /**
     * The database can outlive a test run. A credential under the removed key that a killed run left
     * behind would make every later rotation fail.
     */
    private static void removeWhatAnInterruptedRunLeft(Connection database) throws SQLException {
        try (PreparedStatement delete = database.prepareStatement("delete from credential where key_version = ?")) {
            delete.setInt(1, REMOVED_KEY_VERSION);
            delete.executeUpdate();
        }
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
                "insert into credential (owner_user_id, id, account_id, kind, ciphertext, nonce, key_version, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?)")) {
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
