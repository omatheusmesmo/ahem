package dev.omatheusmesmo.ahem.adapter.in.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ProblemTypeDocumentationTest {

    private static final Path PAGE = Path.of("..", "docs", "content", "docs", "reference", "problems.md");
    private static final String ROW = "| `urn:ahem:problem:";

    @Test
    void theDocumentedTypesAreTheOnesInTheCode() throws IOException {
        List<String> documented;
        try (Stream<String> lines = Files.lines(PAGE)) {
            documented = lines.filter(line -> line.startsWith(ROW))
                    .map(ProblemTypeDocumentationTest::typeStatusTitle)
                    .sorted()
                    .toList();
        }

        List<String> declared = Stream.of(ProblemType.values())
                .map(type -> type.uri() + " " + type.status() + " " + type.title())
                .sorted()
                .toList();

        assertEquals(declared, documented);
    }

    private static String typeStatusTitle(String row) {
        String[] cells = row.split("\\|");
        return cells[1].replace("`", "").strip() + " " + cells[2].strip() + " " + cells[3].strip();
    }
}
