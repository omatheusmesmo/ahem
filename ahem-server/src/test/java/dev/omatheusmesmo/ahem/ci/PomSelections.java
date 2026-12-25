package dev.omatheusmesmo.ahem.ci;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Reads the test selections of the profiles in the POM of this module and applies them to the test classes that
 * exist, the way Surefire and Failsafe do.
 */
final class PomSelections {

    static final Path MODULE = Path.of(System.getProperty("basedir", "")).toAbsolutePath();
    private static final Path TESTS = MODULE.resolve("src/test/java");
    private static final Pattern WILDCARD = Pattern.compile("\\*\\*/|\\*\\*|\\*|\\?");

    private PomSelections() {
    }

    static List<Element> profiles() throws IOException, ParserConfigurationException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return elements(factory.newDocumentBuilder().parse(MODULE.resolve("pom.xml").toFile())
                .getElementsByTagName("profile"));
    }

    static List<Element> children(Element parent, String tag) {
        return elements(parent.getElementsByTagName(tag));
    }

    static List<String> texts(Element parent, String tag) {
        return children(parent, tag).stream().map(element -> element.getTextContent().strip()).toList();
    }

    /**
     * The test source files, relative to the test root, whose names match one of the patterns.
     */
    static List<String> testSources(List<String> antPatterns) throws IOException {
        List<Pattern> named = patterns(antPatterns);
        try (Stream<Path> files = Files.walk(TESTS)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> TESTS.relativize(file).toString().replace('\\', '/'))
                    .filter(file -> matchesAny(named, file))
                    .sorted()
                    .toList();
        }
    }

    private static List<Element> elements(NodeList nodes) {
        return IntStream.range(0, nodes.getLength()).mapToObj(index -> (Element) nodes.item(index)).toList();
    }

    private static List<Pattern> patterns(List<String> antPatterns) {
        return antPatterns.stream().map(PomSelections::pattern).toList();
    }

    /**
     * The path patterns of Surefire: two stars span directories, one star and a question mark stay inside a name.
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

    /**
     * The includes and excludes under one element of the POM, with the given includes when it names none.
     */
    record Selection(List<Pattern> includes, List<Pattern> excludes) {

        static Selection of(Element element, List<String> defaultIncludes) {
            List<String> includes = texts(element, "include");
            return new Selection(patterns(includes.isEmpty() ? defaultIncludes : includes),
                    patterns(texts(element, "exclude")));
        }

        boolean selects(String path) {
            return matchesAny(includes, path) && !matchesAny(excludes, path);
        }

        static List<String> misplaced(Map<String, Selection> selections, List<String> tests) {
            List<String> misplaced = new ArrayList<>();
            for (String test : tests) {
                List<String> selectedBy = selections.entrySet().stream()
                        .filter(entry -> entry.getValue().selects(test))
                        .map(Map.Entry::getKey)
                        .toList();
                if (selectedBy.size() != 1) {
                    misplaced.add(test + " is selected by " + selectedBy);
                }
            }
            return misplaced;
        }
    }
}
