package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class GracefulShutdownIT {

    DevServicesContext devServices;

    @Test
    void sigtermLeavesPublicationResumableAcrossProcessRestart() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        String jdbcUrl = props.get("quarkus.datasource.jdbc.url");
        String dbUser = props.get("quarkus.datasource.username");
        String dbPass = props.get("quarkus.datasource.password");

        UUID accountId = UUID.randomUUID();
        UUID pubId = UUID.randomUUID();
        Instant now = Instant.now().minusSeconds(5);

        int firstPort = freePort();
        int firstManagementPort = freePort();
        Process firstProcess = startServerProcess(firstPort, firstManagementPort, jdbcUrl, dbUser, dbPass);
        try {
            waitForReadiness(firstProcess, firstManagementPort);

            try (Connection db = database()) {
                insertInProgressPublicationWithExpiredLease(db, accountId, pubId, now);
            }

            firstProcess.destroy();
            assertTrue(firstProcess.waitFor(15, TimeUnit.SECONDS), "First server process did not exit on SIGTERM");

            int secondPort = freePort();
            int secondManagementPort = freePort();
            Process restarted = startServerProcess(secondPort, secondManagementPort, jdbcUrl, dbUser, dbPass);
            try {
                waitForReadiness(restarted, secondManagementPort);
                String status = waitForStatus(pubId, "PUBLISHED", Duration.ofSeconds(15));
                assertEquals("PUBLISHED", status);
            } finally {
                restarted.destroy();
                restarted.waitFor(10, TimeUnit.SECONDS);
                restarted.destroyForcibly();
            }
        } finally {
            firstProcess.destroyForcibly();
            try (Connection db = database()) {
                try (PreparedStatement deletePub = db.prepareStatement("delete from publication where account_id = ?")) {
                    deletePub.setObject(1, accountId);
                    deletePub.executeUpdate();
                }
                try (PreparedStatement deleteAcct = db.prepareStatement("delete from social_account where id = ?")) {
                    deleteAcct.setObject(1, accountId);
                    deleteAcct.executeUpdate();
                }
            }
        }
    }

    private Process startServerProcess(int port, int managementPort, String jdbcUrl, String dbUser, String dbPass)
            throws Exception {
        Path mediaDir = Files.createTempDirectory("ahem-shutdown-it-media");
        Path kitsDir = Files.createTempDirectory("ahem-shutdown-it-kits");
        String nativePath = System.getProperty("native.image.path");
        List<String> command;
        if (nativePath != null && Files.isExecutable(Path.of(nativePath))) {
            command = List.of(nativePath);
        } else {
            Path jar = Path.of("target/quarkus-app/quarkus-run.jar").toAbsolutePath();
            String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            command = List.of(javaBin, "-jar", jar.toString());
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        Map<String, String> env = builder.environment();
        env.put("QUARKUS_HTTP_PORT", String.valueOf(port));
        env.put("QUARKUS_MANAGEMENT_PORT", String.valueOf(managementPort));
        env.put("QUARKUS_DATASOURCE_JDBC_URL", jdbcUrl);
        env.put("QUARKUS_DATASOURCE_USERNAME", dbUser);
        env.put("QUARKUS_DATASOURCE_PASSWORD", dbPass);
        env.put("AHEM_MEDIA_ROOT", mediaDir.toString());
        env.put("AHEM_MEDIA_UPLOADS_DIR", mediaDir.resolve(".uploads").toString());
        env.put("AHEM_KITS_ROOT", kitsDir.toString());
        env.put("AHEM_PUBLIC_MEDIA_SIGNING_KEY", Base64.getEncoder().encodeToString(new byte[32]));
        env.put("AHEM_VAULT_KEYS_1", Base64.getEncoder().encodeToString(new byte[32]));
        env.put("AHEM_VAULT_ACTIVE_KEY_VERSION", "1");
        env.put("AHEM_SESSION_ENCRYPTION_KEY", Base64.getEncoder().encodeToString(new byte[32]));
        env.put("AHEM_BOOTSTRAP_API_KEY", "ahm_shutdown_it_bootstrap_key_1234567890");
        env.put("AHEM_SCHEDULER_LOOPBACK_PUBLISHER_ENABLED", "true");
        env.put("AHEM_SCHEDULER_POLL_INTERVAL", "1s");
        env.put("AHEM_RESILIENCE_SHUTDOWN_TIMEOUT", "PT5S");
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        return builder.start();
    }

    private static void waitForReadiness(Process process, int managementPort) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(25));
        URI readyUri = URI.create("http://127.0.0.1:" + managementPort + "/q/health/ready");
        while (Instant.now().isBefore(deadline)) {
            if (!process.isAlive()) {
                throw new IllegalStateException("Spawned server exited early with code " + process.exitValue());
            }
            try {
                HttpURLConnection connection = (HttpURLConnection) readyUri.toURL().openConnection();
                connection.setConnectTimeout(500);
                connection.setReadTimeout(1000);
                connection.setRequestMethod("GET");
                int code = connection.getResponseCode();
                connection.disconnect();
                if (code == 200) {
                    return;
                }
            } catch (Exception ignored) {
            }
            Thread.sleep(200);
        }
        throw new IllegalStateException("Spawned server did not become ready on management port " + managementPort);
    }

    private String waitForStatus(UUID pubId, String expected, Duration timeout) throws Exception {
        Instant deadline = Instant.now().plus(timeout);
        String current = null;
        while (Instant.now().isBefore(deadline)) {
            try (Connection db = database();
                    PreparedStatement query = db.prepareStatement("select status from publication where id = ?")) {
                query.setObject(1, pubId);
                try (ResultSet rs = query.executeQuery()) {
                    if (rs.next()) {
                        current = rs.getString("status");
                        if (expected.equals(current)) {
                            return current;
                        }
                    }
                }
            }
            Thread.sleep(200);
        }
        return current;
    }

    private void insertInProgressPublicationWithExpiredLease(Connection db, UUID accountId, UUID pubId, Instant now)
            throws Exception {
        try (PreparedStatement insertAccount = db.prepareStatement(
                """
                        insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'Shutdown IT', 'ACTIVE', ?, ?)
                        """)) {
            insertAccount.setObject(1, accountId);
            insertAccount.setString(2, "ext-" + accountId);
            insertAccount.setString(3, "@shut-" + accountId);
            insertAccount.setTimestamp(4, Timestamp.from(now));
            insertAccount.setTimestamp(5, Timestamp.from(now));
            insertAccount.executeUpdate();
        }
        try (PreparedStatement insertPub = db.prepareStatement(
                """
                        insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at,
                            approved_at, ai_generated, version, created_at, updated_at)
                        values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, null, ?, 'X', 'X_THREAD', 'PUBLISHING', ?, ?, false, 0, ?, ?)
                        """)) {
            insertPub.setObject(1, pubId);
            insertPub.setObject(2, accountId);
            insertPub.setTimestamp(3, Timestamp.from(now));
            insertPub.setTimestamp(4, Timestamp.from(now));
            insertPub.setTimestamp(5, Timestamp.from(now));
            insertPub.setTimestamp(6, Timestamp.from(now));
            insertPub.executeUpdate();
        }
        try (PreparedStatement insertItem = db.prepareStatement("""
                insert into publication_item (id, publication_id, position, title, text)
                values (?, ?, 0, 'Shutdown IT', 'Resume across restart')
                """)) {
            insertItem.setObject(1, UUID.randomUUID());
            insertItem.setObject(2, pubId);
            insertItem.executeUpdate();
        }
        try (PreparedStatement step0 = db.prepareStatement("""
                insert into publication_step (id, publication_id, position, action, status, external_ref, attempts,
                    wait_count, updated_at)
                values (?, ?, 0, 'prepare', 'DONE', 'prepare-ok', 1, 0, ?)
                """)) {
            step0.setObject(1, UUID.randomUUID());
            step0.setObject(2, pubId);
            step0.setTimestamp(3, Timestamp.from(now));
            step0.executeUpdate();
        }
        try (PreparedStatement step1 = db.prepareStatement("""
                insert into publication_step (id, publication_id, position, action, status, attempts,
                    wait_count, updated_at)
                values (?, ?, 1, 'upload', 'PENDING', 0, 0, ?)
                """)) {
            step1.setObject(1, UUID.randomUUID());
            step1.setObject(2, pubId);
            step1.setTimestamp(3, Timestamp.from(now));
            step1.executeUpdate();
        }
        try (PreparedStatement step2 = db.prepareStatement("""
                insert into publication_step (id, publication_id, position, action, status, attempts,
                    wait_count, updated_at)
                values (?, ?, 2, 'publish', 'PENDING', 0, 0, ?)
                """)) {
            step2.setObject(1, UUID.randomUUID());
            step2.setObject(2, pubId);
            step2.setTimestamp(3, Timestamp.from(now));
            step2.executeUpdate();
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private Connection database() throws Exception {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", props.get("quarkus.datasource.username"));
        credentials.setProperty("password", props.get("quarkus.datasource.password"));
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
