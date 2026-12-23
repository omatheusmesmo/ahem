package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
class OAuthRegistrationCapTest {

    private static final String URL = "quarkus.datasource.jdbc.url";
    private static final String USERNAME = "quarkus.datasource.username";
    private static final String PASSWORD = "quarkus.datasource.password";
    private static final int DEFAULT_CAP = 500;

    @Test
    void refusesRegistrationWhileTheClientsWithoutGrantAreAtTheCap() throws SQLException {
        String prefix = "cap-" + UUID.randomUUID() + "-";
        try {
            fillUpToTheCap(prefix);

            register()
                    .statusCode(429)
                    .body("error", equalTo("temporarily_unavailable"))
                    .body("error_description", containsString("ahem.retention.max-unused-clients"));
        } finally {
            remove(prefix);
        }

        register()
                .statusCode(201)
                .body("client_id", notNullValue());
    }

    /**
     * Where to reach the database of the application under test. The integration test overrides it:
     * there the application runs in another process.
     */
    protected Map<String, String> datasource() {
        Config config = ConfigProvider.getConfig();
        return Map.of(
                URL, config.getValue(URL, String.class),
                USERNAME, config.getValue(USERNAME, String.class),
                PASSWORD, config.getValue(PASSWORD, String.class));
    }

    private static ValidatableResponse register() {
        return given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"cap-test\",\"redirect_uris\":[\"http://127.0.0.1:8765/callback\"]}")
                .when().post("/oauth/register")
                .then();
    }

    private void fillUpToTheCap(String prefix) throws SQLException {
        try (Connection database = database();
                PreparedStatement insert = database.prepareStatement(
                        "insert into oauth_client (id, client_name, redirect_uris, token_endpoint_auth_method,"
                                + " created_at) select ? || n, 'cap', 'http://127.0.0.1/callback', 'none', now()"
                                + " from generate_series(1, ?) n")) {
            insert.setString(1, prefix);
            insert.setInt(2, DEFAULT_CAP);
            insert.executeUpdate();
        }
    }

    private void remove(String prefix) throws SQLException {
        try (Connection database = database();
                PreparedStatement delete = database.prepareStatement("delete from oauth_client where id like ?")) {
            delete.setString(1, prefix + "%");
            delete.executeUpdate();
        }
    }

    private Connection database() throws SQLException {
        Map<String, String> datasource = datasource();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(datasource.get(URL), credentials);
    }
}
