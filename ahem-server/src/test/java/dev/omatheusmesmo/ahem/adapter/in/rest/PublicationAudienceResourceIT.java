package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;

import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class PublicationAudienceResourceIT extends PublicationAudienceResourceTest {

    DevServicesContext devServices;

    @Override
    protected Connection database() throws SQLException {
        Map<String, String> properties = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(properties.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
