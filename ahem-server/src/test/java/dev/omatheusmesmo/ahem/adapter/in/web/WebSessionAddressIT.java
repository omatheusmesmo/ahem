package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(WebSessionAddressIntegrationTestProfile.class)
class WebSessionAddressIT extends WebSessionAddressTest {
}
