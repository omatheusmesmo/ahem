package dev.omatheusmesmo.ahem.adapter.in.security;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(UntrustedProxyTestProfile.class)
class ForwardedHeadersUntrustedProxyIT extends ForwardedHeadersUntrustedProxyTest {
}
