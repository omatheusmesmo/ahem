package dev.omatheusmesmo.ahem.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Appends the peak resident memory of each test JVM to {@code target/test-jvm-memory.txt}, one line per Surefire
 * or Failsafe fork, so that CI shows whether the bound of #361 holds. Linux only: elsewhere it writes nothing.
 */
public class PeakMemoryReport implements LauncherSessionListener {

    private static final Path STATUS = Path.of("/proc/self/status");
    private static final String PEAK = "VmHWM:";

    @Override
    public void launcherSessionClosed(LauncherSession session) {
        if (!Files.isReadable(STATUS)) {
            return;
        }
        try {
            Path report = Path.of(System.getProperty("basedir", ""), "target", "test-jvm-memory.txt");
            Files.createDirectories(report.toAbsolutePath().getParent());
            Files.writeString(report, line(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not report the peak memory of the test JVM", e);
        }
    }

    private static String line() throws IOException {
        String peak = Files.readAllLines(STATUS)
                .stream()
                .filter(entry -> entry.startsWith(PEAK))
                .map(entry -> entry.substring(PEAK.length()).strip())
                .findFirst()
                .orElse("unknown");
        return "test JVM %s (pid %d): peak resident memory %s, max heap %d MiB%n".formatted(
                System.getProperty("test.jvm.slice", "not sliced"), ProcessHandle.current().pid(), peak,
                Runtime.getRuntime().maxMemory() >> 20);
    }
}
