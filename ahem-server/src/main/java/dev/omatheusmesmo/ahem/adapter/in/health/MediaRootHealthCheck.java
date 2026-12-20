package dev.omatheusmesmo.ahem.adapter.in.health;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.application.media.MediaConfig;

/**
 * Verifies the configured media root directory exists and accepts writes before the server reports
 * ready.
 */
@Readiness
@ApplicationScoped
public class MediaRootHealthCheck implements HealthCheck {

    static final String NAME = "Media root writable";

    private final MediaConfig mediaConfig;

    public MediaRootHealthCheck(MediaConfig mediaConfig) {
        this.mediaConfig = mediaConfig;
    }

    @Override
    public HealthCheckResponse call() {
        Path root = Path.of(mediaConfig.root());
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME).withData("path", root.toString());
        try {
            Files.createDirectories(root);
            if (!Files.isDirectory(root)) {
                return response.withData("error", "not a directory").down().build();
            }
            Path probe = Files.createTempFile(root, ".health-", ".tmp");
            try {
                Files.deleteIfExists(probe);
            } finally {
                Files.deleteIfExists(probe);
            }
            return response.up().build();
        } catch (IOException | SecurityException failure) {
            return response.withData("error", failure.getClass().getSimpleName()).down().build();
        }
    }
}
