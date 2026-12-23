package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(ConnectGuidanceWebTest.HttpsProfile.class)
class ConnectGuidanceWebIT extends ConnectGuidanceWebTest {
}
