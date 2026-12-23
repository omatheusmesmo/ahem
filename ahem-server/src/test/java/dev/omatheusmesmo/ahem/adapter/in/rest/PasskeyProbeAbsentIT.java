package dev.omatheusmesmo.ahem.adapter.in.rest;

import org.junit.jupiter.api.condition.DisabledIfSystemProperty;

import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
@DisabledIfSystemProperty(named = "ahem.test.passkey-probe.enabled", matches = "true")
class PasskeyProbeAbsentIT extends PasskeyProbeAbsentTest {
}
