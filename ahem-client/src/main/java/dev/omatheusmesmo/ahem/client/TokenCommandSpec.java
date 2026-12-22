package dev.omatheusmesmo.ahem.client;

import java.time.Duration;
import java.util.List;

/**
 * A command that prints a short lived proxy token on standard output, sent in {@code header}.
 * {@code command} is an argument vector: it is never given to a shell.
 */
public record TokenCommandSpec(String header, List<String> command, Duration timeout) {
}
