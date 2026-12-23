package dev.omatheusmesmo.ahem.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import io.hyperfoil.tools.jjq.value.JqValues;
import io.restassured.path.json.JsonPath;

/**
 * A copy of the log in the production JSON format, written to a file so that the tests of the packaged application
 * can read it as well.
 */
public final class JsonLog {

    private static final Duration PATIENCE = Duration.ofSeconds(10);

    private final Path file;

    public JsonLog(String name) {
        file = Path.of("target", "json-log", name + ".log").toAbsolutePath();
    }

    public Map<String, String> configuration() {
        return Map.of(
                "quarkus.log.handlers", "json-copy",
                "quarkus.log.handler.file.\"json-copy\".enabled", "true",
                "quarkus.log.handler.file.\"json-copy\".path", file.toString(),
                "quarkus.log.handler.file.\"json-copy\".rotation.file-suffix", "",
                "quarkus.log.handler.file.\"json-copy\".filter", "ahem-redaction",
                "quarkus.log.handler.file.\"json-copy\".json.enabled", "true");
    }

    /**
     * The access line is written after the response was sent, so this waits for a line that is not there yet.
     */
    public JsonPath await(String description, Predicate<JsonPath> wanted) {
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        while (true) {
            for (String line : lines()) {
                JqValues.parse(line);
                JsonPath event = JsonPath.from(line);
                if (wanted.test(event)) {
                    return event;
                }
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("No log line for: " + description);
            }
            pause();
        }
    }

    public JsonPath await(String event, String field, String value) {
        return await(event + " with " + field + "=" + value, line -> event.equals(line.getString("mdc.event"))
                && value.equals(line.getString("mdc." + field)));
    }

    public String text() {
        return String.join("\n", lines());
    }

    /**
     * The last line can be half written, so only lines that end with a line break count.
     */
    private List<String> lines() {
        try {
            String text = Files.exists(file) ? Files.readString(file) : "";
            return text.substring(0, text.lastIndexOf('\n') + 1).lines().toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
