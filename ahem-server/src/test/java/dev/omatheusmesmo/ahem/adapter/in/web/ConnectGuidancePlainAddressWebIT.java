package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(ConnectGuidancePlainAddressWebTest.PlainAddressProfile.class)
class ConnectGuidancePlainAddressWebIT extends ConnectGuidancePlainAddressWebTest {
}
