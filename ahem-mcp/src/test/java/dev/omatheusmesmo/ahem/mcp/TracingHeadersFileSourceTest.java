package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TracingHeadersFileSourceTest {

    @TempDir
    Path directory;

    @Test
    void readsTheHeadersFromTheNamedFile() throws IOException {
        Path file = Files.writeString(directory.resolve("headers"), "authorization=Bearer abc\n");

        Map<String, String> resolved = TracingHeadersFileSource
                .read(Map.of("AHEM_TRACING_HEADERS_FILE", file.toString()));

        assertEquals("authorization=Bearer abc", resolved.get("AHEM_TRACING_HEADERS"));
    }

    @Test
    void staysSilentWithoutTheVariableAndFailsOnAFileThatIsNotThere() {
        assertTrue(TracingHeadersFileSource.read(Map.of()).isEmpty());
        assertThrows(IllegalStateException.class, () -> TracingHeadersFileSource
                .read(Map.of("AHEM_TRACING_HEADERS_FILE", directory.resolve("missing").toString())));
    }
}
