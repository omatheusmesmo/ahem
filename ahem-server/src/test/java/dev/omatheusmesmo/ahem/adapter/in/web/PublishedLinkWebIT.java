package dev.omatheusmesmo.ahem.adapter.in.web;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;

import org.postgresql.Driver;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class PublishedLinkWebIT extends PublishedLinkWebTest {

    DevServicesContext devServices;

    @Override
    Connection database() throws SQLException {
        Map<String, String> properties = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", properties.get("quarkus.datasource.username"));
        credentials.setProperty("password", properties.get("quarkus.datasource.password"));
        return new Driver().connect(properties.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
