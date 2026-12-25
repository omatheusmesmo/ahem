package dev.omatheusmesmo.ahem.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import dev.omatheusmesmo.ahem.ci.PomSelections.Selection;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * The Surefire executions of the {@code test-slices} profile bound the memory of the test JVMs (#361). Each test
 * profile starts the application once more in its JVM and the earlier starts are not released, so what one
 * execution needs grows with its profiles, not with its classes. An execution that reaches the bound is split in
 * two in the POM.
 */
class TestSlicesTest {

    private static final int MAX_PROFILES_PER_JVM = 20;
    private static final String PROFILE = "test-slices";
    private static final List<String> SUREFIRE_DEFAULTS = List.of("**/Test*.java", "**/*Test.java",
            "**/*Tests.java", "**/*TestCase.java");

    @Test
    void everyTestRunsInExactlyOneSlice() throws IOException, ParserConfigurationException, SAXException {
        Map<String, Selection> slices = slices();

        assertFalse(slices.isEmpty(), "pom.xml has no " + PROFILE + " profile");
        assertEquals(List.of(), Selection.misplaced(slices, PomSelections.testSources(SUREFIRE_DEFAULTS)));
    }

    @Test
    void noSliceStartsMoreApplicationsThanItsHeapHolds()
            throws IOException, ParserConfigurationException, SAXException {
        List<String> tests = PomSelections.testSources(SUREFIRE_DEFAULTS);

        slices().forEach((name, slice) -> {
            long profiles = profiles(tests.stream().filter(slice::selects));

            assertTrue(profiles > 0, () -> "The slice " + name + " runs no Quarkus test");
            assertTrue(profiles <= MAX_PROFILES_PER_JVM, () -> "The slice " + name + " has " + profiles
                    + " test profiles and one JVM holds " + MAX_PROFILES_PER_JVM + ": split it in ahem-server/pom.xml");
        });
    }

    private static Map<String, Selection> slices() throws IOException, ParserConfigurationException, SAXException {
        Element profile = PomSelections.profiles()
                .stream()
                .filter(candidate -> PomSelections.texts(candidate, "id").getFirst().equals(PROFILE))
                .findFirst()
                .orElseThrow();
        Map<String, Selection> slices = new LinkedHashMap<>();
        PomSelections.children(profile, "execution")
                .forEach(execution -> slices.put(PomSelections.texts(execution, "id").getFirst(),
                        Selection.of(execution, SUREFIRE_DEFAULTS)));
        return slices;
    }

    private static long profiles(Stream<String> sources) {
        return sources.map(TestSlicesTest::load)
                .filter(type -> !Modifier.isAbstract(type.getModifiers()))
                .filter(type -> annotation(type, QuarkusTest.class).isPresent())
                .map(type -> annotation(type, TestProfile.class).<Object> map(TestProfile::value).orElse(Void.class))
                .distinct()
                .count();
    }

    private static Class<?> load(String source) {
        String name = source.substring(0, source.length() - ".java".length()).replace('/', '.');
        try {
            return Class.forName(name, false, TestSlicesTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("No class for the test source " + source, e);
        }
    }

    private static <A extends Annotation> Optional<A> annotation(Class<?> type, Class<A> annotation) {
        return Stream.<Class<?>> iterate(type, Objects::nonNull, Class::getSuperclass)
                .map(current -> current.getAnnotation(annotation))
                .filter(Objects::nonNull)
                .findFirst();
    }
}
