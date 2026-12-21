package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.application.security.AppUserService;
import io.quarkus.runtime.StartupEvent;

/**
 * Seeds the initial admin user into {@code app_user} on first startup when the table is empty.
 * Once seeded, {@code ahem.admin.*} configuration values are ignored for authentication.
 */
@ApplicationScoped
public class AppUserBootstrap {

    private final AdminConfig config;
    private final AppUserService users;

    public AppUserBootstrap(AdminConfig config, AppUserService users) {
        this.config = config;
        this.users = users;
    }

    void onStart(@Observes StartupEvent started) {
        config.passwordHash()
                .map(String::strip)
                .filter(hash -> !hash.isEmpty())
                .ifPresent(hash -> users.seedIfEmpty(config.username(), hash));
    }
}
