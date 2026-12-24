package dev.omatheusmesmo.ahem.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * The integration tests run in CI in parts, one per {@code it-shard-<name>} profile of this module. A class that no
 * profile selects would silently stop running there, and one that two select would run twice, so the profiles are
 * read from the POM and checked against the classes that exist.
 */
class IntegrationShardsTest {

    private static final Path MODULE = Path.of(System.getProperty("basedir", "")).toAbsolutePath();
    private static final Path TESTS = MODULE.resolve("src/test/java");
    private static final Path WORKFLOW = MODULE.resolveSibling(".github/workflows/ci.yml");
    private static final String PROFILE_PREFIX = "it-shard-";
    private static final List<String> FAILSAFE_DEFAULTS = List.of("**/IT*.java", "**/*IT.java", "**/*ITCase.java");
    private static final Pattern WILDCARD = Pattern.compile("\\*\\*/|\\*\\*|\\*|\\?");
    private static final Pattern MATRIX = Pattern.compile("(?m)^\\s+shard: \\[([^\\]]*)]");

    @Test
    void everyIntegrationTestRunsInExactlyOneShard() throws IOException, ParserConfigurationException, SAXException {
        Map<String, Shard> shards = shards();
        Map<String, Integer> classes = new TreeMap<>();
        shards.keySet().forEach(name -> classes.put(name, 0));
        List<String> misplaced = new ArrayList<>();

        for (String test : integrationTests()) {
            List<String> selectedBy = shards.entrySet().stream()
                    .filter(shard -> shard.getValue().selects(test))
                    .map(Map.Entry::getKey)
                    .toList();
            selectedBy.forEach(name -> classes.merge(name, 1, Integer::sum));
            if (selectedBy.size() != 1) {
                misplaced.add(test + " is selected by " + selectedBy);
            }
        }

        assertFalse(shards.isEmpty(), "pom.xml has no " + PROFILE_PREFIX + " profile");
        assertEquals(List.of(), misplaced);
        assertFalse(classes.containsValue(0), "A shard selects no integration test: " + classes);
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

    private static List<String> integrationTests() throws IOException {
        List<Pattern> named = patterns(FAILSAFE_DEFAULTS);
        try (Stream<Path> files = Files.walk(TESTS)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> TESTS.relativize(file).toString().replace('\\', '/'))
                    .filter(file -> matchesAny(named, file))
                    .sorted()
                    .toList();
        }
    }

    private static Map<String, Shard> shards() throws IOException, ParserConfigurationException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        NodeList profiles = factory.newDocumentBuilder().parse(MODULE.resolve("pom.xml").toFile())
                .getElementsByTagName("profile");
        Map<String, Shard> shards = new TreeMap<>();
        for (int index = 0; index < profiles.getLength(); index++) {
            Element profile = (Element) profiles.item(index);
            String id = texts(profile, "id").getFirst();
            if (id.startsWith(PROFILE_PREFIX)) {
                List<String> includes = texts(profile, "include");
                shards.put(id.substring(PROFILE_PREFIX.length()), new Shard(
                        patterns(includes.isEmpty() ? FAILSAFE_DEFAULTS : includes),
                        patterns(texts(profile, "exclude"))));
            }
        }
        return shards;
    }

    private static List<String> texts(Element parent, String tag) {
        NodeList found = parent.getElementsByTagName(tag);
        List<String> texts = new ArrayList<>();
        for (int index = 0; index < found.getLength(); index++) {
            texts.add(found.item(index).getTextContent().strip());
        }
        return texts;
    }

    private static List<Pattern> patterns(List<String> antPatterns) {
        return antPatterns.stream().map(IntegrationShardsTest::pattern).toList();
    }

    /**
     * The path patterns of Failsafe: two stars span directories, one star and a question mark stay inside a name.
     */
    private static Pattern pattern(String antPattern) {
        StringBuilder regex = new StringBuilder();
        Matcher wildcard = WILDCARD.matcher(antPattern);
        int from = 0;
        while (wildcard.find()) {
            regex.append(Pattern.quote(antPattern.substring(from, wildcard.start())));
            regex.append(switch (wildcard.group()) {
                case "**/" -> "(?:.*/)?";
                case "**" -> ".*";
                case "*" -> "[^/]*";
                default -> "[^/]";
            });
            from = wildcard.end();
        }
        regex.append(Pattern.quote(antPattern.substring(from)));
        return Pattern.compile(regex.toString());
    }

    private static boolean matchesAny(List<Pattern> patterns, String path) {
        return patterns.stream().anyMatch(pattern -> pattern.matcher(path).matches());
    }

    private record Shard(List<Pattern> includes, List<Pattern> excludes) {

        boolean selects(String path) {
            return matchesAny(includes, path) && !matchesAny(excludes, path);
        }
    }
}
