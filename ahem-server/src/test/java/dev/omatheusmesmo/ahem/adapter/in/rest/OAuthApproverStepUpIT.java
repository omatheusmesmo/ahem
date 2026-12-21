package dev.omatheusmesmo.ahem.adapter.in.rest;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(OAuthApproverStepUpTestProfile.class)
class OAuthApproverStepUpIT extends OAuthApproverStepUpTest {
}
