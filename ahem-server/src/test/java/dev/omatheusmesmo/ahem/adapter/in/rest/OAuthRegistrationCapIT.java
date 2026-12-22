package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class OAuthRegistrationCapIT extends OAuthRegistrationCapTest {

    DevServicesContext devServices;

    @Override
    protected Map<String, String> datasource() {
        return devServices.devServicesProperties();
    }
}
