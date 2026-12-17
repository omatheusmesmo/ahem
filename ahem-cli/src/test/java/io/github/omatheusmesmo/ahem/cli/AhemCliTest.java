package io.github.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class AhemCliTest {

    @Test
    @Launch(value = {}, exitCode = 0)
    void printsVersionAndExitsWithZero(LaunchResult result) {
        assertEquals(0, result.exitCode());
        assertTrue(result.getOutputStream().stream().anyMatch(line -> line.matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?")),
                result::getOutput);
    }
}
