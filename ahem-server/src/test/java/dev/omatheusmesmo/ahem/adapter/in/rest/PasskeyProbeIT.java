package dev.omatheusmesmo.ahem.adapter.in.rest;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

/**
 * The native gate of #324. It runs only when the application was built with the probe, which CI does.
 */
@QuarkusIntegrationTest
@TestProfile(PasskeyProbeProfile.class)
@EnabledIfSystemProperty(named = "ahem.test.passkey-probe.enabled", matches = "true")
class PasskeyProbeIT extends PasskeyProbeTest {
}
