package dev.omatheusmesmo.ahem.adapter.in.security;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(RateLimitInstanceUnauthorizedTestProfile.class)
class RateLimitInstanceUnauthorizedIT extends RateLimitInstanceUnauthorizedTest {
}
