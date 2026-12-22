package dev.omatheusmesmo.ahem.cli.skill;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller.Action;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller.Installation;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller.Removal;

class SkillInstallerTest {

    private final SkillInstaller installer = new SkillInstaller("1.0.0");

    @TempDir
    Path temp;

    private SkillTarget target() {
        return SkillTarget.of(SkillTarget.Agent.CLAUDE, temp);
    }

    @Test
    void installsEveryFileUnderTheAgentDirectoryAndIsIdempotent() throws Exception {
        Installation first = installer.install(target(), false);
        Installation second = installer.install(target(), false);

        Path directory = temp.toAbsolutePath().resolve(".claude/skills/ahem");
        assertEquals(Action.INSTALLED, first.action());
        assertNull(first.previousVersion());
        assertEquals(directory, first.directory());
        for (String file : SkillBundle.FILES) {
            assertArrayEquals(SkillBundle.read(file), Files.readAllBytes(directory.resolve(file)), file);
        }
        assertEquals(Action.UNCHANGED, second.action());
        assertEquals(List.of(), second.written());
    }

    @Test
    void listsEveryPackagedFile() throws IOException, URISyntaxException {
        Path root = Path.of("src/main/resources/skill/ahem");
        try (Stream<Path> files = Files.walk(root)) {
            List<String> found = files.filter(Files::isRegularFile)
                    .map(file -> root.relativize(file).toString().replace('\\', '/')).sorted().toList();
            assertEquals(SkillBundle.FILES.stream().sorted().toList(), found);
        }
    }

    @Test
    void anotherVersionReplacesTheCopyAndNamesBothVersions() throws Exception {
        new SkillInstaller("0.9.0").install(target(), false);

        Installation upgrade = installer.install(target(), false);

        assertEquals(Action.UPDATED, upgrade.action());
        assertEquals("0.9.0", upgrade.previousVersion());
        assertEquals("1.0.0", upgrade.version());
    }

    @Test
    void editedFileSurvivesUnlessForced() throws Exception {
        Path skill = installer.install(target(), false).directory().resolve("SKILL.md");
        Files.writeString(skill, "mine");

        CliException refused = assertThrows(CliException.class, () -> installer.install(target(), false));

        assertTrue(refused.detail().contains("SKILL.md"), refused.detail());
        assertEquals("mine", Files.readString(skill));
        assertEquals(List.of("SKILL.md"), installer.install(target(), true).overwritten());
        assertArrayEquals(SkillBundle.read("SKILL.md"), Files.readAllBytes(skill));
    }

    @Test
    void aSkillSomeoneElseWroteIsNotOverwritten() throws Exception {
        Path skill = target().directory().resolve("SKILL.md");
        Files.createDirectories(skill.getParent());
        Files.writeString(skill, "someone else");

        assertThrows(CliException.class, () -> installer.install(target(), false));

        assertEquals("someone else", Files.readString(skill));
        assertFalse(Files.exists(target().directory().resolve("references")));
    }

    @Test
    void uninstallRemovesOnlyWhatWasInstalled() throws Exception {
        Path directory = installer.install(target(), false).directory();
        Path notes = Files.writeString(directory.resolve("notes.md"), "keep");
        Path edited = Files.writeString(directory.resolve("references/cli.md"), "edited");

        Removal removal = installer.uninstall(target(), false);

        assertEquals(List.of("references/cli.md"), removal.kept());
        assertTrue(Files.exists(notes));
        assertTrue(Files.exists(edited));
        assertFalse(Files.exists(directory.resolve("SKILL.md")));

        installer.uninstall(target(), true);

        assertFalse(Files.exists(edited));
        assertTrue(Files.exists(notes));
    }

    @Test
    void uninstallRemovesTheEmptyDirectory() throws Exception {
        Path directory = installer.install(target(), false).directory();

        installer.uninstall(target(), false);

        assertFalse(Files.exists(directory));
    }

    @Test
    void uninstallTouchesNothingWithoutAMarker() throws Exception {
        Path skill = target().directory().resolve("SKILL.md");
        Files.createDirectories(skill.getParent());
        Files.writeString(skill, "someone else");

        assertFalse(installer.uninstall(target(), true).managed());
        assertTrue(Files.exists(skill));
    }

    @Test
    void aMarkerCannotPointOutsideTheSkill() throws Exception {
        Path directory = installer.install(target(), false).directory();
        Path outside = Files.writeString(directory.resolveSibling("outside.md"), "x");
        Path marker = directory.resolve(SkillMarker.FILE_NAME);
        Files.writeString(marker, Files.readString(marker) + "0".repeat(64) + "  references/../../outside.md\n");

        installer.uninstall(target(), true);

        assertTrue(Files.exists(outside));
    }

    @Test
    void refusesADirectoryLinkThatLeavesTheTarget(@TempDir Path elsewhere) throws Exception {
        Files.createSymbolicLink(temp.resolve(".claude"), elsewhere);

        assertThrows(CliException.class, () -> installer.install(target(), true));

        try (Stream<Path> written = Files.list(elsewhere)) {
            assertEquals(0, written.count());
        }
    }

    @Test
    void refusesAFileThatIsASymbolicLink(@TempDir Path elsewhere) throws Exception {
        Path secret = Files.writeString(elsewhere.resolve("secret"), "keep");
        Files.createDirectories(target().directory());
        Files.createSymbolicLink(target().directory().resolve("SKILL.md"), secret);

        assertThrows(CliException.class, () -> installer.install(target(), true));

        assertEquals("keep", Files.readString(secret));
    }
}
