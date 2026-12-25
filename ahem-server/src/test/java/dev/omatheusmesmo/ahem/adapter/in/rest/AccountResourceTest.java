package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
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
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@QuarkusTest
class AccountResourceTest {

    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";

    @Test
    void enforcesRolesOnAccountEndpoints() {
        given().when().get("/api/v1/accounts").then().statusCode(401);
        given().when().get("/api/v1/accounts/health").then().statusCode(401);
        given().when().post("/api/v1/accounts/connect/linkedin").then().statusCode(401);
        given().when().delete("/api/v1/accounts/" + UUID.randomUUID()).then().statusCode(401);

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/accounts")
                .then().statusCode(200);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/accounts/health")
                .then().statusCode(200);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().post("/api/v1/accounts/connect/linkedin")
                .then().statusCode(403);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().delete("/api/v1/accounts/" + UUID.randomUUID())
                .then().statusCode(403);
    }

    @Test
    void connectRejectsDisabledNetworkWithProblemAndUnknownNetworkWithNotFound() {
        ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/linkedin")
                .then()
                .statusCode(422)
                .contentType("application/problem+json")
                .body("detail", containsString("ahem.networks.linkedin.enabled=true"));

        ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/mastodon")
                .then()
                .statusCode(404)
                .contentType("application/problem+json");
    }

    @Test
    void publicCallbackAcceptsAnonymousRequestAndRejectsUnknownState() {
        given()
                .queryParam("code", "abc")
                .queryParam("state", "unknown-" + UUID.randomUUID())
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json");
    }

    @Test
    void listsGetsHealthAndDeletesAccountWithCredentials() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        String secretToken = "secret-access-" + UUID.randomUUID();
        Instant now = Instant.now();

        try (Connection database = database()) {
            insertAccount(database, first, "LINKEDIN", "@first-" + first, now.minusSeconds(20));
            insertAccount(database, second, "YOUTUBE", "@second-" + second, now.minusSeconds(10));
            insertCredential(database, first, CredentialKind.ACCESS_TOKEN, secretToken, now.plus(Duration.ofDays(30)));
        }

        try {
            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .queryParam("page", 0)
                    .queryParam("size", 100)
                    .when().get("/api/v1/accounts")
                    .then()
                    .statusCode(200)
                    .body("id", hasItem(first.toString()))
                    .body("id", hasItem(second.toString()))
                    .body(not(containsString(secretToken)));

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/accounts/" + first)
                    .then()
                    .statusCode(200)
                    .body("network", equalTo("linkedin"))
                    .body("handle", equalTo("@first-" + first));

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .queryParam("page", 0)
                    .queryParam("size", 100)
                    .when().get("/api/v1/accounts/health")
                    .then()
                    .statusCode(200)
                    .body("find { it.accountId == '" + first + "' }.healthStatus", equalTo("HEALTHY"));

            ApiKeys.asAdmin()
                    .when().delete("/api/v1/accounts/" + first)
                    .then().statusCode(204);

            ApiKeys.asAdmin()
                    .when().get("/api/v1/admin/audit?size=100")
                    .then().statusCode(200)
                    .body("findAll { it.action == 'ACCOUNT_DISCONNECTED' }.target", hasItem(first + " LinkedIn"))
                    .body(not(containsString("@first-" + first)));

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/accounts/" + first)
                    .then().statusCode(404);

            try (Connection database = database();
                    PreparedStatement countCreds = database
                            .prepareStatement("select count(*) from credential where account_id = ?")) {
                countCreds.setObject(1, first);
                try (ResultSet rows = countCreds.executeQuery()) {
                    rows.next();
                    assertEquals(0, rows.getInt(1));
                }
            }
            assertFalse(ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + first).statusCode() == 204);
        } finally {
            ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + first);
            ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + second);
        }
    }

    @Test
    void theLimitOfAnXPostFollowsTheAccount() throws Exception {
        UUID usual = UUID.randomUUID();
        UUID premium = UUID.randomUUID();
        try (Connection database = database()) {
            insertAccount(database, usual, "X", "@usual-" + usual, Instant.now());
            insertAccount(database, premium, "X", "@premium-" + premium, Instant.now());
            try (PreparedStatement update = database
                    .prepareStatement("update social_account set long_posts = true where id = ?")) {
                update.setObject(1, premium);
                update.executeUpdate();
            }
        }

        try {
            ApiKeys.asAdmin().when().get("/api/v1/accounts/" + premium)
                    .then().statusCode(200).body("longPosts", equalTo(true));
            ApiKeys.asAdmin().when().get("/api/v1/formats")
                    .then().statusCode(200)
                    .body("find { it.format == 'X_THREAD' }.maxText", equalTo(280))
                    .body("find { it.format == 'X_THREAD' }.maxTextLongPosts", equalTo(25000));
            ApiKeys.asAdmin().queryParam("accountId", premium).when().get("/api/v1/formats")
                    .then().statusCode(200)
                    .body("find { it.format == 'X_THREAD' }.maxText", equalTo(25000));
            ApiKeys.asAdmin().queryParam("accountId", UUID.randomUUID()).when().get("/api/v1/formats")
                    .then().statusCode(404);

            createPost(usual, "a".repeat(281))
                    .then().statusCode(422).body(containsString("280 characters"));
            createPost(premium, "a".repeat(281)).then().statusCode(201);
            createPost(premium, "a".repeat(25_001))
                    .then().statusCode(422).body(containsString("25000 characters"));
        } finally {
            ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + usual);
            ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + premium);
        }
    }

    private static Response createPost(UUID account, String text) {
        return ApiKeys.asAdmin().contentType(ContentType.JSON)
                .body(Map.of("accountId", account.toString(), "format", "X_THREAD", "items",
                        List.of(Map.of("text", text))))
                .when().post("/api/v1/publications");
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

    private static void insertAccount(Connection database, UUID id, String network, String handle, Instant createdAt)
            throws SQLException {
        try (PreparedStatement insert = database.prepareStatement(
                "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            Timestamp timestamp = Timestamp.from(createdAt);
            insert.setObject(1, id);
            insert.setString(2, network);
            insert.setString(3, "ext-" + id);
            insert.setString(4, handle);
            insert.setTimestamp(5, timestamp);
            insert.setTimestamp(6, timestamp);
            insert.executeUpdate();
        }
    }

    private static void insertCredential(
            Connection database,
            UUID account,
            CredentialKind kind,
            String token,
            Instant expiresAt) throws Exception {
        SecretKey key = new SecretKeySpec(Base64.getDecoder().decode(SecurityTestResource.VAULT_KEY_2), "AES");
        AesGcmCipher.Sealed sealed = AesGcmCipher.encrypt(key, token.getBytes(StandardCharsets.UTF_8),
                EncryptedCredentialVault.associatedData(account, kind), new SecureRandom());
        try (PreparedStatement insert = database.prepareStatement(
                "insert into credential (owner_user_id, id, account_id, kind, ciphertext, nonce, key_version, expires_at, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.now());
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, account);
            insert.setString(3, kind.name());
            insert.setBytes(4, sealed.ciphertext());
            insert.setBytes(5, sealed.nonce());
            insert.setInt(6, SecurityTestResource.ACTIVE_VAULT_KEY_VERSION);
            insert.setTimestamp(7, Timestamp.from(expiresAt));
            insert.setTimestamp(8, now);
            insert.setTimestamp(9, now);
            insert.executeUpdate();
        }
    }
}
