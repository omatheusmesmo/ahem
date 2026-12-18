package dev.omatheusmesmo.ahem.application.kits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.kit.KitManifest;
import dev.omatheusmesmo.ahem.kit.KitProblemKind;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class KitManifestReaderTest {

    @Inject
    KitManifestReader reader;

    @Test
    void parsesAhemJsonWithQuarkusJackson(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("ahem.json"),
                """
                        {
                          "series": { "slug": "parsed-kit", "title": "Parsed", "timezone": "UTC" }
                        }
                        """);

        var problems = new ArrayList<dev.omatheusmesmo.ahem.kit.KitProblem>();
        KitManifest manifest = reader.readIfPresent(root, problems);

        assertTrue(problems.isEmpty());
        assertEquals("parsed-kit", manifest.series().slug());
    }

    @Test
    void reportsParseErrors(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("ahem.json"), "{ not json");

        var problems = new ArrayList<dev.omatheusmesmo.ahem.kit.KitProblem>();
        KitManifest manifest = reader.readIfPresent(root, problems);

        assertEquals(null, manifest);
        assertEquals(1, problems.size());
        assertEquals(KitProblemKind.PARSE_ERROR, problems.getFirst().kind());
    }
}
