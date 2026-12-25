package dev.omatheusmesmo.ahem.adapter.in.rest;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class MediaUploadTicketIT extends MediaUploadTicketTest {

    DevServicesContext devServices;

    @Override
    protected String databaseUrl() {
        return devServices.devServicesProperties().get("quarkus.datasource.jdbc.url");
    }
}
