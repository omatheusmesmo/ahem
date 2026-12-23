package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class SkillAndMcpCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();

    record Installed(String action, String directory, String version) {
    }

    record Snippet(String client, String url, String serverUrl, String snippet, String note) {
    }

    @Test
    void installsIntoADirectoryAndReportsItAsJson(QuarkusMainLauncher launcher, @TempDir Path dir) {
        LaunchResult result = launcher.launch("skill", "install", "--dir", dir.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Installed installed = MAPPER.fromJson(result.getOutput(), Installed.class);
        assertEquals("installed", installed.action());
        assertEquals(dir.toAbsolutePath().resolve("ahem").toString(), installed.directory());
        assertTrue(Files.isRegularFile(dir.resolve("ahem/SKILL.md")));
    }

    @Test
    void refusesToMixDirWithTarget(QuarkusMainLauncher launcher, @TempDir Path dir) {
        LaunchResult result = launcher.launch("skill", "install", "--dir", dir.toString(), "--target", "claude");

        assertEquals(2, result.exitCode());
        assertFalse(Files.exists(dir.resolve("ahem")));
    }

    @Test
    void showPrintsTheSkillAsMarkdown(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("skill", "show");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().startsWith("---"), result::getOutput);
        assertTrue(result.getOutput().contains("name: ahem"), result::getOutput);
    }

    @Test
    void mcpConfigNeverPrintsTheKey(QuarkusMainLauncher launcher) {
        for (String client : new String[] { "claude-code", "claude-desktop", "generic" }) {
            LaunchResult result = launcher.launch("mcp", "config", "--client", client, "--api-key", "ahm_secret",
                    "--server", "https://ahem.example.com");

            assertEquals(0, result.exitCode(), result::getErrorOutput);
            assertTrue(result.getOutput().contains("ahm_..."), result::getOutput);
            assertTrue(result.getOutput().contains("http://localhost:8081/mcp"), result::getOutput);
            assertFalse(result.getOutput().contains("ahm_secret"), result::getOutput);
            assertFalse(result.getErrorOutput().contains("ahm_secret"), result::getErrorOutput);
        }
    }

    @Test
    void mcpConfigAsJsonNamesTheConfiguredServer(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("mcp", "config", "--output", "json", "--server",
                "https://ahem.example.com", "--url", "https://mcp.example.com/mcp");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Snippet snippet = MAPPER.fromJson(result.getOutput(), Snippet.class);
        assertEquals("https://ahem.example.com", snippet.serverUrl());
        assertTrue(snippet.snippet().contains("https://mcp.example.com/mcp"), snippet::snippet);
    }

    @Test
    void mcpConfigRefusesAUrlThatWouldNeedQuoting(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("mcp", "config", "--url", "http://localhost/mcp?$(id)");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
    }
}
