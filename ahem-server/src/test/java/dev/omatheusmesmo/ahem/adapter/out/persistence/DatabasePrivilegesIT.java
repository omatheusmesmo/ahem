package dev.omatheusmesmo.ahem.adapter.out.persistence;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * The same privileges, on the database that the packaged application migrated.
 */
@QuarkusIntegrationTest
class DatabasePrivilegesIT extends DatabasePrivilegesTest {

    DevServicesContext devServices;

    @Override
    protected String jdbcUrl() {
        return devServices.devServicesProperties().get("quarkus.datasource.jdbc.url");
    }
}
