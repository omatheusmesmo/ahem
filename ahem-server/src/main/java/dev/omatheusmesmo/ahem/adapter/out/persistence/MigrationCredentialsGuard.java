package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.Config;

import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start when only one of the migration user and password is set. Quarkus would then ignore
 * both and migrate as the datasource user, so a half-configured second role would go unnoticed.
 */
@ApplicationScoped
public class MigrationCredentialsGuard {

    static final String MIGRATION_USERNAME = "quarkus.flyway.username";
    static final String MIGRATION_PASSWORD = "quarkus.flyway.password";

    private final Config config;

    public MigrationCredentialsGuard(Config config) {
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        verify(config.getOptionalValue(MIGRATION_USERNAME, String.class),
                config.getOptionalValue(MIGRATION_PASSWORD, String.class));
    }

    static void verify(Optional<String> username, Optional<String> password) {
        if (username.isPresent() != password.isPresent()) {
            throw new IllegalStateException("Only one of the migration user (AHEM_DB_MIGRATION_USER) and password"
                    + " (AHEM_DB_MIGRATION_PASSWORD) is set. Set both to migrate with a separate owner role, or"
                    + " neither to use the datasource user.");
        }
    }
}
