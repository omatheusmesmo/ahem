package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class CsrfTestProfile implements QuarkusTestProfile {

    static final String USERNAME = "csrf-admin";

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("ahem.admin.username", USERNAME);
    }
}
