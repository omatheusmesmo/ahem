package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(UiPasskeyProfile.class)
class UiPasskeySignInIT extends UiPasskeySignInTest {
}
