package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Starts the packaged application a second time with every documented secret variable given only as a
 * {@code _FILE}. The set of variables comes from {@code deploy/.env.example} and the documentation, so a new secret
 * variable is covered without touching this test.
 */
@QuarkusIntegrationTest
class SecretFilesStartupIT {

    private static final Path ENV_EXAMPLE = Path.of("..", "deploy", ".env.example");
    private static final Path DOCUMENTATION = Path.of("..", "docs", "content");
    private static final Path ARTIFACT = Path.of("target", "quarkus-artifact.properties");
    private static final Pattern SECRET_VARIABLE = Pattern.compile(
            "(?<![A-Z0-9_])(AHEM_[A-Z0-9_]*?"
                    + "(?:_PASSWORD|_PASSWORD_HASH|_SECRET|_SECRET_ID|_ROLE_ID|_TOKEN|_SIGNING_KEY|_ENCRYPTION_KEY"
                    + "|_API_KEY|_KEYS_[0-9]+))(?:_FILE)?(?![A-Z0-9_])");
    private static final String DATASOURCE_PASSWORD = "QUARKUS_DATASOURCE_PASSWORD";
    private static final String FILLER = "made-up-secret-value-for-the-startup-test";
    private static final Duration START_TIMEOUT = Duration.ofSeconds(90);

    DevServicesContext devServices;

    @Test
    void startsWithEverySecretGivenAsAFile(@TempDir Path directory) throws Exception {
        Set<String> variables = documentedSecretVariables();
        assertTrue(variables.containsAll(List.of("AHEM_SESSION_ENCRYPTION_KEY", "AHEM_DB_MIGRATION_PASSWORD",
                "AHEM_BOOTSTRAP_API_KEY", "AHEM_ADMIN_PASSWORD_HASH", "AHEM_PUBLIC_MEDIA_SIGNING_KEY",
                "AHEM_VAULT_KEYS_1", "AHEM_NETWORKS_X_CLIENT_SECRET", "AHEM_NOTIFY_WEBHOOK_SECRET",
                "AHEM_VAULT_TRANSIT_TOKEN")), () -> "Secret variables found in the documentation: " + variables);
        variables.add(DATASOURCE_PASSWORD);

        Map<String, String> secrets = new TreeMap<>();
        variables.forEach(variable -> secrets.put(variable, valueFor(variable)));

        String log = startAndReadLog(directory, secrets);

        secrets.forEach((variable, value) -> {
            if (value.length() >= 20) {
                assertFalse(log.contains(value), "The log shows the value of " + variable);
            }
        });
        assertFalse(log.contains("Configuration validation failed"), log);
        assertTrue(log.contains("Listening on:"), log);
    }

    private String startAndReadLog(Path directory, Map<String, String> secrets)
            throws IOException, InterruptedException {
        Path logFile = directory.resolve("application.log");
        ProcessBuilder builder = new ProcessBuilder(command(directory))
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile());
        Map<String, String> environment = builder.environment();
        environment.keySet().removeIf(name -> name.startsWith("AHEM_") || name.startsWith("QUARKUS_"));
        environment.put("AHEM_DB_MIGRATION_USER", SecurityTestResource.OWNER_DB_USER);
        for (Map.Entry<String, String> secret : secrets.entrySet()) {
            Path file = directory.resolve(secret.getKey());
            Files.writeString(file, secret.getValue() + "\n", StandardCharsets.UTF_8);
            environment.put(secret.getKey() + "_FILE", file.toString());
        }

        Process process = builder.start();
        try {
            long deadline = System.nanoTime() + START_TIMEOUT.toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                if (read(logFile).contains("Listening on:")) {
                    break;
                }
                Thread.sleep(200);
            }
            return read(logFile);
        } finally {
            process.destroy();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        }
    }

    private static String read(Path logFile) throws IOException {
        return new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
    }

    private List<String> command(Path directory) throws IOException {
        Properties artifact = new Properties();
        try (Reader reader = Files.newBufferedReader(ARTIFACT)) {
            artifact.load(reader);
        }
        String type = artifact.getProperty("type");
        assumeTrue(type.equals("jar") || type.equals("native"), "Only a jar or a native executable is launched here");
        String path = ARTIFACT.resolveSibling(artifact.getProperty("path")).toAbsolutePath().toString();

        List<String> command = new ArrayList<>();
        if (type.equals("jar")) {
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        } else {
            command.add(path);
        }
        Map<String, String> settings = Map.of(
                "quarkus.http.port", "0",
                "quarkus.management.port", "0",
                "quarkus.datasource.jdbc.url",
                devServices.devServicesProperties().get("quarkus.datasource.jdbc.url"),
                "quarkus.datasource.username", SecurityTestResource.RUNTIME_DB_USER,
                "ahem.vault.active-key-version", String.valueOf(SecurityTestResource.ACTIVE_VAULT_KEY_VERSION),
                "ahem.media.root", directory.resolve("media").toString(),
                "ahem.media.uploads-dir", directory.resolve("uploads").toString(),
                "ahem.kits.root", directory.resolve("kits").toString(),
                "quarkus.scheduler.enabled", "false");
        settings.forEach((key, value) -> command.add("-D" + key + "=" + value));
        if (type.equals("jar")) {
            command.add("-jar");
            command.add(path);
        }
        return command;
    }

    private static Set<String> documentedSecretVariables() throws IOException {
        List<Path> sources = new ArrayList<>();
        sources.add(ENV_EXAMPLE);
        try (Stream<Path> pages = Files.walk(DOCUMENTATION)) {
            pages.filter(page -> page.toString().endsWith(".md")).forEach(sources::add);
        }
        Set<String> variables = new TreeSet<>();
        for (Path source : sources) {
            Matcher matcher = SECRET_VARIABLE.matcher(Files.readString(source, StandardCharsets.UTF_8));
            while (matcher.find()) {
                variables.add(matcher.group(1));
            }
        }
        if (variables.isEmpty()) {
            fail("No secret variable found in " + sources);
        }
        return variables;
    }

    private static String valueFor(String variable) {
        return switch (variable) {
            case "AHEM_SESSION_ENCRYPTION_KEY" -> "made-up-session-encryption-key-for-the-test";
            case "AHEM_PUBLIC_MEDIA_SIGNING_KEY" -> SecurityTestResource.PUBLIC_MEDIA_SIGNING_KEY;
            case "AHEM_VAULT_KEYS_1" -> SecurityTestResource.VAULT_KEY_1;
            case "AHEM_VAULT_KEYS_2" -> SecurityTestResource.VAULT_KEY_2;
            case "AHEM_VAULT_KEYS_3" -> Base64.getEncoder()
                    .encodeToString("test-only-vault-key-number-three".getBytes(StandardCharsets.US_ASCII));
            case "AHEM_BOOTSTRAP_API_KEY" -> SecurityTestResource.ADMIN_KEY;
            case "AHEM_ADMIN_PASSWORD_HASH" -> new Argon2idPasswordHasher()
                    .hash(SecurityTestResource.ADMIN_PASSWORD.toCharArray(), 64, 1, 1);
            case "AHEM_DB_MIGRATION_PASSWORD" -> SecurityTestResource.OWNER_DB_PASSWORD;
            case DATASOURCE_PASSWORD -> SecurityTestResource.RUNTIME_DB_PASSWORD;
            default -> FILLER;
        };
    }
}
