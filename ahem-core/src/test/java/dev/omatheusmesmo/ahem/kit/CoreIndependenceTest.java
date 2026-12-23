package dev.omatheusmesmo.ahem.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class CoreIndependenceTest {

    private static final Path TRACING = Path.of("src/main/java/dev/omatheusmesmo/ahem/tracing");

    @Test
    void onlyTracingUsesQuarkus() throws IOException {
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            List<Path> offenders = sources.filter(source -> source.toString().endsWith(".java"))
                    .filter(source -> !source.startsWith(TRACING))
                    .filter(source -> read(source).contains("io.quarkus."))
                    .toList();

            assertEquals(List.of(), offenders);
        }
    }

    private static String read(Path source) {
        try {
            return Files.readString(source);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
