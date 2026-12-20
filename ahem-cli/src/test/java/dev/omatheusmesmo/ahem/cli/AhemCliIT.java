package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;
import io.quarkus.test.junit.main.QuarkusMainLauncher;

@QuarkusMainIntegrationTest
class AhemCliIT {

    private static final JqMapper MAPPER = JqMapper.create();

    record Version(String name, String version, String commit, String sourceUrl, String license) {
    }

    @Test
    void versionPrintsCleanJsonOnStandardOutput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version");

        assertEquals(0, result.exitCode());
        String version = MAPPER.fromJson(result.getOutput(), Version.class).version();
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertFalse(result.getOutput().contains("\u001b"));
    }

    @Test
    void versionVerbosePrintsSourceUrlCommitAndLicense(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--verbose");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Version json = MAPPER.fromJson(result.getOutput(), Version.class);
        assertTrue(json.version().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertFalse(json.commit() == null || json.commit().isBlank(), result::getOutput);
        assertEquals("https://github.com/omatheusmesmo/ahem", json.sourceUrl());
        assertEquals("AGPL-3.0-only", json.license());
    }

    @Test
    void unreachableServerExitsWithCodeFour(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("info", "--server", "http://127.0.0.1:1");

        assertEquals(4, result.exitCode());
        assertEquals("", result.getOutput());
    }

    @Test
    void unknownOptionExitsWithCodeTwo(QuarkusMainLauncher launcher) {
        assertEquals(2, launcher.launch("version", "--bogus").exitCode());
    }
}
