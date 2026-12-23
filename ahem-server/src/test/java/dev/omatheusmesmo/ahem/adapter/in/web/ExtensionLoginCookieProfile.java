package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Passkeys on, with the identity probe compiled in. */
public class ExtensionLoginCookieProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.passkeys.origin", UiPasskeyProfile.ORIGIN,
                "it.identity-probe.enabled", "true");
    }
}
