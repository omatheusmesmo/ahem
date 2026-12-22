package dev.omatheusmesmo.ahem.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Fails when a variable of {@code deploy/.env.example}, set or commented out, is named on no documentation
 * page. A name counts only as a whole word, so a longer name does not cover a shorter one.
 */
class ConfigurationKeysDocumentedTest {

    private static final Path ENV_EXAMPLE = Path.of("..", "deploy", ".env.example");
    private static final Path PAGES = Path.of("content");
    private static final Pattern ASSIGNMENT = Pattern.compile("(?m)^(?:# )?([A-Z][A-Z0-9_]+)=");
    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]+");

    @Test
    void everyKeyOfTheExampleFileIsOnAPage() throws IOException {
        Set<String> keys = ASSIGNMENT.matcher(Files.readString(ENV_EXAMPLE))
                .results()
                .map(match -> match.group(1))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        assertFalse(keys.isEmpty(), "no keys found in " + ENV_EXAMPLE);

        Set<String> documented;
        try (Stream<Path> pages = Files.walk(PAGES)) {
            documented = pages.filter(page -> page.toString().endsWith(".md"))
                    .flatMap(page -> NAME.matcher(read(page)).results().map(MatchResult::group))
                    .collect(Collectors.toSet());
        }

        keys.removeAll(documented);
        assertEquals(Set.of(), keys, "keys of " + ENV_EXAMPLE + " that are on no documentation page");
    }

    private static String read(Path page) {
        try {
            return Files.readString(page);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
