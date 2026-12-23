package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.aesh.command.CommandDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.cli.command.AhemRootCommand;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class HelpTest {

    @ParameterizedTest
    @ValueSource(strings = { "--help", "-h" })
    void rootHelpListsTheCommands(String flag, QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch(flag);

        assertHelp(result, "Drive an Ahem server from a terminal", "version", "pub");
    }

    @ParameterizedTest
    @ValueSource(strings = { "--help", "-h" })
    void groupHelpListsTheSubcommands(String flag, QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("pub", flag);

        assertHelp(result, "Create, schedule, approve and manage publications", "create", "publish-now");
    }

    @ParameterizedTest
    @ValueSource(strings = { "--help", "-h" })
    void leafHelpListsTheOptionsEvenWithRequiredOnesMissing(String flag, QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("pub", "create", flag);

        assertHelp(result, "Create a draft publication", "--account", "Connected account id", "--text-file",
                "--server", "--help");
    }

    @Test
    void leafHelpDescribesTheArguments(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("media", "upload", "--help");

        assertHelp(result, "Arguments:", "Path of each file to upload");
    }

    @Test
    void versionOptionPrintsWhatTheVersionCommandPrints(QuarkusMainLauncher launcher) {
        LaunchResult option = launcher.launch("--version");
        LaunchResult command = launcher.launch("version");

        assertEquals(0, option.exitCode(), option::getErrorOutput);
        assertEquals(command.getOutput(), option.getOutput());
        assertEquals("", option.getErrorOutput());
    }

    @Test
    void unknownOptionIsStillAUsageError(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("pub", "create", "--bogus");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        assertTrue(result.getErrorOutput().contains("--bogus"), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("ahem pub create --help"), result::getErrorOutput);
    }

    @Test
    void everyCommandOffersHelp() {
        List<String> without = new ArrayList<>();
        collectWithoutHelp(AhemRootCommand.class, without);

        assertEquals(List.of(), without);
    }

    private static void collectWithoutHelp(Class<?> command, List<String> without) {
        CommandDefinition definition = command.getAnnotation(CommandDefinition.class);
        if (!definition.generateHelp()) {
            without.add(command.getSimpleName());
        }
        for (Class<?> child : definition.groupCommands()) {
            collectWithoutHelp(child, without);
        }
    }

    private static void assertHelp(LaunchResult result, String... expected) {
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("", result.getErrorOutput());
        for (String text : expected) {
            assertTrue(result.getOutput().contains(text), result::getOutput);
        }
    }
}
