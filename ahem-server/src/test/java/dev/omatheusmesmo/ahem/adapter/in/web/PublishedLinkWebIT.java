package dev.omatheusmesmo.ahem.adapter.in.web;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class PublishedLinkWebIT extends PublishedLinkWebTest {

    DevServicesContext devServices;

    @Override
    Connection database() throws SQLException {
        Map<String, String> properties = devServices.devServicesProperties();
        return DriverManager.getConnection(properties.get("quarkus.datasource.jdbc.url"),
                properties.get("quarkus.datasource.username"), properties.get("quarkus.datasource.password"));
    }
}
