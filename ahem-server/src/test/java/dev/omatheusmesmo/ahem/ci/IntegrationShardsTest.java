package dev.omatheusmesmo.ahem.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import dev.omatheusmesmo.ahem.ci.PomSelections.Selection;

/**
 * The integration tests run in CI in parts, one per {@code it-shard-<name>} profile of this module. A class that no
 * profile selects would silently stop running there, and one that two select would run twice, so the profiles are
 * read from the POM and checked against the classes that exist.
 */
class IntegrationShardsTest {

    private static final Path WORKFLOW = PomSelections.MODULE.resolveSibling(".github/workflows/ci.yml");
    private static final String PROFILE_PREFIX = "it-shard-";
    private static final List<String> FAILSAFE_DEFAULTS = List.of("**/IT*.java", "**/*IT.java", "**/*ITCase.java");
    private static final Pattern MATRIX = Pattern.compile("(?m)^\\s+shard: \\[([^\\]]*)]");

    @Test
    void everyIntegrationTestRunsInExactlyOneShard() throws IOException, ParserConfigurationException, SAXException {
        Map<String, Selection> shards = shards();
        List<String> tests = PomSelections.testSources(FAILSAFE_DEFAULTS);

        assertFalse(shards.isEmpty(), "pom.xml has no " + PROFILE_PREFIX + " profile");
        assertEquals(List.of(), Selection.misplaced(shards, tests));
        shards.forEach((name, shard) -> assertTrue(tests.stream().anyMatch(shard::selects),
                () -> "The shard " + name + " selects no integration test"));
    }

    @Test
    void theWorkflowRunsEveryShard() throws IOException, ParserConfigurationException, SAXException {
        assumeTrue(Files.isRegularFile(WORKFLOW), "Built without the workflows of the repository");

        Matcher matrix = MATRIX.matcher(Files.readString(WORKFLOW));
        assertTrue(matrix.find(), "ci.yml has no shard matrix");
        TreeSet<String> inWorkflow = new TreeSet<>(
                Stream.of(matrix.group(1).split(",")).map(String::strip).toList());

        assertEquals(new TreeSet<>(shards().keySet()), inWorkflow);
    }

    private static Map<String, Selection> shards() throws IOException, ParserConfigurationException, SAXException {
        Map<String, Selection> shards = new TreeMap<>();
        for (Element profile : PomSelections.profiles()) {
            String id = PomSelections.texts(profile, "id").getFirst();
            if (id.startsWith(PROFILE_PREFIX)) {
                shards.put(id.substring(PROFILE_PREFIX.length()), Selection.of(profile, FAILSAFE_DEFAULTS));
            }
        }
        return shards;
    }
}
