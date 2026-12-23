package dev.omatheusmesmo.ahem.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs the proxy token command: no shell, an absolute program path, no standard input, standard error
 * discarded, a time limit and a bounded output that is only ever held as a {@link Secret}. The Ahem
 * API key and the static proxy values are not passed on to the program.
 */
final class TokenCommand {

    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(120);

    private final List<String> command;
    private final Duration timeout;

    TokenCommand(TokenCommandSpec spec) {
        if (spec.command() == null || spec.command().isEmpty() || spec.command().stream().anyMatch(a -> a == null)) {
            throw new ProxyConfigurationException("The proxy token command needs the program and its arguments");
        }
        if (!isAbsolute(spec.command().getFirst())) {
            throw new ProxyConfigurationException(
                    "The proxy token command must start with the absolute path of the program; PATH is not searched");
        }
        this.command = List.copyOf(spec.command());
        this.timeout = spec.timeout() == null ? DEFAULT_TIMEOUT : spec.timeout();
        if (timeout.compareTo(Duration.ofSeconds(1)) < 0 || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new ProxyConfigurationException(
                    "The proxy token command timeout must be between 1 and " + MAX_TIMEOUT.toSeconds() + " seconds");
        }
    }

    Secret run() {
        Process process = start();
        CompletableFuture<byte[]> output = new CompletableFuture<>();
        Thread.ofPlatform().daemon().name("proxy-token-output").start(() -> drain(process, output));
        try {
            long deadline = System.nanoTime() + timeout.toNanos();
            byte[] bytes = output.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (bytes.length > HeaderRules.MAX_VALUE_LENGTH) {
                throw new ProxyTokenException("The proxy token command printed more than "
                        + HeaderRules.MAX_VALUE_LENGTH + " bytes");
            }
            if (!process.waitFor(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
                throw timedOut();
            }
            if (process.exitValue() != 0) {
                throw new ProxyTokenException("The proxy token command " + program() + " exited with status "
                        + process.exitValue() + "; run it in a terminal to see why");
            }
            return token(new String(bytes, StandardCharsets.UTF_8).strip());
        } catch (TimeoutException slow) {
            throw timedOut();
        } catch (ExecutionException failure) {
            throw new ProxyTokenException("Cannot read the output of the proxy token command " + program());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ProxyTokenException("Interrupted while waiting for the proxy token command");
        } finally {
            kill(process);
        }
    }

    private Process start() {
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().keySet().removeIf(name -> name.startsWith("AHEM_API_KEY")
                || name.startsWith(ProxyEnvironment.VALUE_PREFIX));
        try {
            Process process = builder.start();
            process.getOutputStream().close();
            return process;
        } catch (IOException failure) {
            throw new ProxyTokenException("Cannot start the proxy token command " + program());
        }
    }

    private static void drain(Process process, CompletableFuture<byte[]> output) {
        try (InputStream in = process.getInputStream()) {
            output.complete(in.readNBytes(HeaderRules.MAX_VALUE_LENGTH + 1));
        } catch (IOException failure) {
            output.completeExceptionally(failure);
        }
    }

    private Secret token(String value) {
        if (!HeaderRules.isValue(value)) {
            throw new ProxyTokenException("The proxy token command " + program()
                    + " must print the token alone on one line, and it printed something else");
        }
        return Secret.of(value);
    }

    private ProxyTokenException timedOut() {
        return new ProxyTokenException("The proxy token command " + program() + " did not finish within "
                + timeout.toSeconds() + " seconds");
    }

    private String program() {
        return command.getFirst();
    }

    private static boolean isAbsolute(String program) {
        try {
            return Path.of(program).isAbsolute();
        } catch (InvalidPathException invalid) {
            return false;
        }
    }

    private static void kill(Process process) {
        if (process.isAlive()) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }
}
